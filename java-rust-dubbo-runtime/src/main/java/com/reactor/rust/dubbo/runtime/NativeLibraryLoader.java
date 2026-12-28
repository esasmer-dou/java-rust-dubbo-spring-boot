package com.reactor.rust.dubbo.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

final class NativeLibraryLoader {
    private static final String EXPLICIT_PATH = "reactor.dubbo.native.path";
    private static final int STREAM_BUFFER_BYTES = 16 * 1024;
    private static final AtomicLong STAGING_SEQUENCE = new AtomicLong();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private NativeLibraryLoader() {
    }

    static void load() {
        String explicit = System.getProperty(EXPLICIT_PATH);
        if (explicit != null && !explicit.isBlank()) {
            System.load(Path.of(explicit).toAbsolutePath().normalize().toString());
            return;
        }

        String resource = resourceName();
        try {
            byte[] buffer = new byte[STREAM_BUFFER_BYTES];
            Sha256 sha = new Sha256();
            long totalBytes = 0L;
            try (InputStream input = NativeLibraryLoader.class.getResourceAsStream(resource)) {
                if (input == null) {
                    throw new DubboNativeException(
                            "Native Dubbo library is missing: " + resource
                                    + ". Set -D" + EXPLICIT_PATH + "=/absolute/path/to/library");
                }
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (read > 0) {
                        sha.update(buffer, 0, read);
                        totalBytes += read;
                    }
                }
            }
            String hash = sha.digestHex16();
            String fileName = resource.substring(resource.lastIndexOf('/') + 1);
            Path target = Path.of(System.getProperty("user.home"), ".java-rust-dubbo", "native", hash, fileName);
            installFromResource(target, resource, totalBytes, buffer);
            System.load(target.toAbsolutePath().toString());
        } catch (IOException exception) {
            throw new DubboNativeException("Failed to install the native Dubbo library", exception);
        }
    }

    private static void installFromResource(Path target, String resource, long expectedBytes, byte[] buffer)
            throws IOException {
        Path parent = target.getParent();
        Files.createDirectories(parent);
        if (Files.exists(target) && Files.size(target) == expectedBytes) {
            return;
        }
        Path staging = createStagingFile(parent, target.getFileName().toString());
        try {
            try (InputStream input = NativeLibraryLoader.class.getResourceAsStream(resource);
                 OutputStream output = Files.newOutputStream(staging, StandardOpenOption.WRITE,
                         StandardOpenOption.TRUNCATE_EXISTING)) {
                if (input == null) {
                    throw new DubboNativeException(
                            "Native Dubbo library is missing: " + resource
                                    + ". Set -D" + EXPLICIT_PATH + "=/absolute/path/to/library");
                }
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (read > 0) {
                        output.write(buffer, 0, read);
                    }
                }
            }
            moveIntoPlace(staging, target);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    static void install(Path target, byte[] binary) throws IOException {
        Path parent = target.getParent();
        Files.createDirectories(parent);
        if (Files.exists(target) && Files.size(target) == binary.length) {
            return;
        }
        Path staging = createStagingFile(parent, target.getFileName().toString());
        try {
            Files.write(staging, binary);
            moveIntoPlace(staging, target);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private static void moveIntoPlace(Path staging, Path target) throws IOException {
        try {
            Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException moveFailure) {
            // Another JVM may already have published and mapped the same DLL.
            try {
                if (Files.isRegularFile(target) && Files.mismatch(staging, target) == -1) {
                    return;
                }
            } catch (IOException verificationFailure) {
                moveFailure.addSuppressed(verificationFailure);
            }
            throw moveFailure;
        }
    }

    private static Path createStagingFile(Path directory, String prefix) throws IOException {
        long pid = ProcessHandle.current().pid();
        for (int attempt = 0; attempt < 64; attempt++) {
            long seq = STAGING_SEQUENCE.incrementAndGet();
            String name = prefix + '.' + pid + '.' + System.nanoTime() + '.' + seq + ".staging";
            Path candidate = directory.resolve(name);
            try {
                Files.newByteChannel(candidate, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).close();
                return candidate;
            } catch (FileAlreadyExistsException ignored) {
                // Retry with next sequence value.
            }
        }
        throw new IOException("Could not create unique staging file in " + directory);
    }

    private static String resourceName() {
        return resourceName(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    static String resourceName(String operatingSystem, String architecture) {
        String os = operatingSystem.toLowerCase(Locale.ROOT);
        String arch = architecture.toLowerCase(Locale.ROOT);
        if ((os.contains("mac") || os.contains("darwin")) && isArm64(arch)) {
            return "/native/librust_dubbo-macos-aarch64.dylib";
        }
        if (os.contains("win") && isX64(arch)) {
            return "/native/rust_dubbo-windows-x64.dll";
        }
        if (os.contains("linux") && isX64(arch)) {
            return "/native/librust_dubbo-linux-x64.so";
        }
        throw new DubboNativeException(
                "Unsupported native Dubbo platform: os=" + operatingSystem + ", arch=" + architecture
                        + ". Supported platforms: Windows x64, Linux x64, macOS ARM64");
    }

    private static boolean isX64(String architecture) {
        return architecture.equals("amd64") || architecture.equals("x86_64") || architecture.equals("x64");
    }

    private static boolean isArm64(String architecture) {
        return architecture.equals("aarch64") || architecture.equals("arm64");
    }

    static String sha256(byte[] value) {
        Sha256 sha = new Sha256();
        sha.update(value, 0, value.length);
        return sha.digestHex();
    }

    /** Zero-JCA streaming FIPS 180-4 SHA-256 to avoid loading JCA providers on native bootstrap. */
    private static final class Sha256 {
        private static final int[] K = {
                0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
                0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
                0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
                0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
                0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
                0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
                0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
                0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
        };

        private final int[] state = {
                0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
                0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
        };
        private final byte[] block = new byte[64];
        private final int[] w = new int[64];
        private int blockPos;
        private long totalBytes;

        void update(byte[] data, int offset, int length) {
            totalBytes += length;
            int pos = offset;
            int end = offset + length;
            if (blockPos > 0) {
                int take = Math.min(64 - blockPos, end - pos);
                System.arraycopy(data, pos, block, blockPos, take);
                blockPos += take;
                pos += take;
                if (blockPos == 64) {
                    compress(block, 0);
                    blockPos = 0;
                }
            }
            while (end - pos >= 64) {
                compress(data, pos);
                pos += 64;
            }
            if (pos < end) {
                int rem = end - pos;
                System.arraycopy(data, pos, block, 0, rem);
                blockPos = rem;
            }
        }

        String digestHex16() {
            finish();
            char[] out = new char[16];
            writeHexWord(state[0], out, 0);
            writeHexWord(state[1], out, 8);
            return new String(out);
        }

        String digestHex() {
            finish();
            char[] out = new char[64];
            for (int i = 0; i < 8; i++) {
                writeHexWord(state[i], out, i * 8);
            }
            return new String(out);
        }

        private void finish() {
            long bitLength = totalBytes * 8L;
            block[blockPos++] = (byte) 0x80;
            if (blockPos > 56) {
                while (blockPos < 64) {
                    block[blockPos++] = 0;
                }
                compress(block, 0);
                blockPos = 0;
            }
            while (blockPos < 56) {
                block[blockPos++] = 0;
            }
            for (int i = 0; i < 8; i++) {
                block[56 + i] = (byte) (bitLength >>> (56 - i * 8));
            }
            compress(block, 0);
            blockPos = 0;
        }

        private void compress(byte[] src, int off) {
            for (int i = 0; i < 16; i++) {
                int j = off + (i << 2);
                w[i] = ((src[j] & 0xff) << 24)
                        | ((src[j + 1] & 0xff) << 16)
                        | ((src[j + 2] & 0xff) << 8)
                        | (src[j + 3] & 0xff);
            }
            for (int i = 16; i < 64; i++) {
                int s0 = Integer.rotateRight(w[i - 15], 7) ^ Integer.rotateRight(w[i - 15], 18) ^ (w[i - 15] >>> 3);
                int s1 = Integer.rotateRight(w[i - 2], 17) ^ Integer.rotateRight(w[i - 2], 19) ^ (w[i - 2] >>> 10);
                w[i] = w[i - 16] + s0 + w[i - 7] + s1;
            }
            int a = state[0], b = state[1], c = state[2], d = state[3];
            int e = state[4], f = state[5], g = state[6], h = state[7];
            for (int i = 0; i < 64; i++) {
                int s1 = Integer.rotateRight(e, 6) ^ Integer.rotateRight(e, 11) ^ Integer.rotateRight(e, 25);
                int ch = (e & f) ^ (~e & g);
                int temp1 = h + s1 + ch + K[i] + w[i];
                int s0 = Integer.rotateRight(a, 2) ^ Integer.rotateRight(a, 13) ^ Integer.rotateRight(a, 22);
                int maj = (a & b) ^ (a & c) ^ (b & c);
                int temp2 = s0 + maj;
                h = g;
                g = f;
                f = e;
                e = d + temp1;
                d = c;
                c = b;
                b = a;
                a = temp1 + temp2;
            }
            state[0] += a; state[1] += b; state[2] += c; state[3] += d;
            state[4] += e; state[5] += f; state[6] += g; state[7] += h;
        }

        private static void writeHexWord(int word, char[] out, int off) {
            out[off] = HEX[(word >>> 28) & 0xf];
            out[off + 1] = HEX[(word >>> 24) & 0xf];
            out[off + 2] = HEX[(word >>> 20) & 0xf];
            out[off + 3] = HEX[(word >>> 16) & 0xf];
            out[off + 4] = HEX[(word >>> 12) & 0xf];
            out[off + 5] = HEX[(word >>> 8) & 0xf];
            out[off + 6] = HEX[(word >>> 4) & 0xf];
            out[off + 7] = HEX[word & 0xf];
        }
    }
}
