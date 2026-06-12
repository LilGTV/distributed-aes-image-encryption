#include <mpi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <openssl/evp.h>

#define AES_BLOCK 16

static void hex_to_bytes(const char *hex, unsigned char *out, int n)
{
    for (int i = 0; i < n; i++)
        sscanf(hex + 2 * i, "%02hhx", &out[i]);
}

static const EVP_CIPHER *pick_cipher(int klen, const char *mode)
{
    if (!strcmp(mode, "ECB") && klen == 16)
        return EVP_aes_128_ecb();
    else if (!strcmp(mode, "ECB") && klen == 24)
        return EVP_aes_192_ecb();
    else if (!strcmp(mode, "ECB") && klen == 32)
        return EVP_aes_256_ecb();
    else if (!strcmp(mode, "CBC") && klen == 16)
        return EVP_aes_128_cbc();
    else if (!strcmp(mode, "CBC") && klen == 24)
        return EVP_aes_192_cbc();
    else if (!strcmp(mode, "CBC") && klen == 32)
        return EVP_aes_256_cbc();
    else if (!strcmp(mode, "CTR") && klen == 16)
        return EVP_aes_128_ctr();
    else if (!strcmp(mode, "CTR") && klen == 24)
        return EVP_aes_192_ctr();
    else if (!strcmp(mode, "CTR") && klen == 32)
        return EVP_aes_256_ctr();
    else if (!strcmp(mode, "OFB") && klen == 16)
        return EVP_aes_128_ofb();
    else if (!strcmp(mode, "OFB") && klen == 24)
        return EVP_aes_192_ofb();
    else if (!strcmp(mode, "OFB") && klen == 32)
        return EVP_aes_256_ofb();
    else if (!strcmp(mode, "CFB") && klen == 16)
        return EVP_aes_128_cfb128();
    else if (!strcmp(mode, "CFB") && klen == 24)
        return EVP_aes_192_cfb128();
    else if (!strcmp(mode, "CFB") && klen == 32)
        return EVP_aes_256_cfb128();
    return NULL;
}

static int process_chunk(const unsigned char *in, int in_len,
                         unsigned char *out,
                         const unsigned char *key, int klen,
                         const EVP_CIPHER *cipher, int encrypt,
                         const char *mode)
{
    static const unsigned char zero_iv[16] = {0};
    int nb = in_len / AES_BLOCK;
    int rem = in_len % AES_BLOCK;

    if (!strcmp(mode, "ECB"))
    {
#pragma omp parallel for schedule(static)
        for (int b = 0; b < nb; b++)
        {
            EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
            EVP_CipherInit_ex(ctx, cipher, NULL, key, NULL, encrypt);
            EVP_CIPHER_CTX_set_padding(ctx, 0);
            int n = 0;
            EVP_CipherUpdate(ctx, out + b * AES_BLOCK, &n,
                             in + b * AES_BLOCK, AES_BLOCK);
            EVP_CIPHER_CTX_free(ctx);
        }
    }
    else
    {
        EVP_CIPHER_CTX *ctx = EVP_CIPHER_CTX_new();
        EVP_CipherInit_ex(ctx, cipher, NULL, key, zero_iv, encrypt);
        EVP_CIPHER_CTX_set_padding(ctx, 0);
        int n1 = 0, n2 = 0;
        if (nb > 0)
            EVP_CipherUpdate(ctx, out, &n1, in, nb * AES_BLOCK);
        EVP_CipherFinal_ex(ctx, out + n1, &n2);
        EVP_CIPHER_CTX_free(ctx);
    }

    if (rem)
        memcpy(out + nb * AES_BLOCK, in + nb * AES_BLOCK, rem);

    return in_len;
}

int main(int argc, char *argv[])
{
    MPI_Init(&argc, &argv);

    int rank, nprocs;
    MPI_Comm_rank(MPI_COMM_WORLD, &rank);
    MPI_Comm_size(MPI_COMM_WORLD, &nprocs);

    if (argc != 6)
    {
        if (rank == 0)
            fprintf(stderr, "Usage: %s <input.bmp> <output.bmp> <hex_key> encrypt|decrypt ECB|CBC|CTR|OFB|CFB\n", argv[0]);
        MPI_Finalize();
        return 1;
    }

    const char *in_file = argv[1];
    const char *out_file = argv[2];
    const char *hex_key = argv[3];
    const char *op = argv[4];
    const char *mode = argv[5];
    int encrypt = !strcmp(op, "encrypt");
    int klen = (int)strlen(hex_key) / 2;

    unsigned char key[32] = {0};
    hex_to_bytes(hex_key, key, klen);

    const EVP_CIPHER *cipher = pick_cipher(klen, mode);
    if (!cipher)
    {
        if (rank == 0)
            fprintf(stderr, "Unsupported mode/keylen: %s %d\n", mode, klen);
        MPI_Finalize();
        return 1;
    }

    unsigned char *file_buf = NULL;
    long file_size = 0;
    uint32_t pix_off = 0;
    long pix_size = 0;
    int *csizes = NULL;
    int *displs = NULL;

    if (rank == 0)
    {
        FILE *f = fopen(in_file, "rb");
        if (!f)
        {
            perror("open input");
            MPI_Abort(MPI_COMM_WORLD, 1);
        }
        fseek(f, 0, SEEK_END);
        file_size = ftell(f);
        rewind(f);
        file_buf = malloc(file_size);
        fread(file_buf, 1, file_size, f);
        fclose(f);

        memcpy(&pix_off, file_buf + 10, 4);
        pix_size = file_size - (long)pix_off;

        csizes = calloc(nprocs, sizeof(int));
        displs = calloc(nprocs, sizeof(int));

        long base = pix_size / nprocs;
        long rem = pix_size % nprocs;
        long cur = 0;
        for (int i = 0; i < nprocs; i++)
        {
            long raw = base + (i < rem ? 1 : 0);
            if (i < nprocs - 1)
            {
                long aligned = (raw / AES_BLOCK) * AES_BLOCK;
                if (aligned < AES_BLOCK)
                    aligned = AES_BLOCK;
                csizes[i] = (int)aligned;
            }
            else
            {
                csizes[i] = (int)(pix_size - cur);
            }
            displs[i] = (int)cur;
            cur += csizes[i];
        }
    }

    MPI_Bcast(&pix_off, 1, MPI_UNSIGNED, 0, MPI_COMM_WORLD);

    int my_size = 0;
    MPI_Scatter(csizes, 1, MPI_INT, &my_size, 1, MPI_INT, 0, MPI_COMM_WORLD);

    unsigned char *chunk = malloc(my_size);
    if (rank == 0)
    {
        memcpy(chunk, file_buf + pix_off + displs[0], csizes[0]);
        for (int i = 1; i < nprocs; i++)
            MPI_Send(file_buf + pix_off + displs[i], csizes[i],
                     MPI_BYTE, i, 0, MPI_COMM_WORLD);
    }
    else
    {
        MPI_Recv(chunk, my_size, MPI_BYTE, 0, 0, MPI_COMM_WORLD, MPI_STATUS_IGNORE);
    }

    unsigned char *processed = malloc(my_size + AES_BLOCK);
    int out_len = process_chunk(chunk, my_size, processed,
                                key, klen, cipher, encrypt, mode);
    free(chunk);

    if (rank == 0)
    {
        unsigned char *pix_out = malloc(pix_size + (long)nprocs * AES_BLOCK);
        memcpy(pix_out + displs[0], processed, out_len);

        for (int i = 1; i < nprocs; i++)
        {
            int rlen;
            MPI_Recv(&rlen, 1, MPI_INT, i, 1, MPI_COMM_WORLD, MPI_STATUS_IGNORE);
            MPI_Recv(pix_out + displs[i], rlen, MPI_BYTE, i, 2,
                     MPI_COMM_WORLD, MPI_STATUS_IGNORE);
        }

        FILE *out = fopen(out_file, "wb");
        fwrite(file_buf, 1, pix_off, out);
        fwrite(pix_out, 1, pix_size, out);
        fclose(out);

        free(pix_out);
        free(file_buf);
        free(csizes);
        free(displs);
        printf("[MPI rank 0] %s -> %s (%s %s) done.\n", in_file, out_file, op, mode);
    }
    else
    {
        MPI_Send(&out_len, 1, MPI_INT, 0, 1, MPI_COMM_WORLD);
        MPI_Send(processed, out_len, MPI_BYTE, 0, 2, MPI_COMM_WORLD);
    }

    free(processed);
    MPI_Finalize();
    return 0;
}
