package demo.brain;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.LongConsumer;
import java.util.zip.GZIPInputStream;

/** The two files with the brain. They are too large for the repository, and come from its releases the first time. */
enum Data {

    WIRING("wiring.bin", 49_226_783, "554b94aeb77bacb49c0d1ec2f5149903789c4790712a71c61f5688bede4e6680"),
    SHAPES("shapes.bin", 117_421_825, "a34d4ba7f6444bc6d30c0e670512f41eb3db8ef225c278d8ea406b6b590def26");

    private static final String FROM = "https://github.com/kotselidis/a-brain-in-a-jar/releases/download/data-1/";

    final String file;
    final long packed; // bytes to download
    private final String sum;

    Data(String file, long packed, String sum) {
        this.file = file;
        this.packed = packed;
        this.sum = sum;
    }

    boolean missing(Path folder) {
        return !Files.exists(folder.resolve(file));
    }

    /** @param progress hears how many bytes have come */
    void fetch(Path folder, LongConsumer progress) throws Exception {
        try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var answer = client.send(HttpRequest.newBuilder(URI.create(FROM + file + ".gz")).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (var in = answer.body()) {
                if (answer.statusCode() != 200) {
                    throw new IOException("GitHub does not give out " + file + " (" + answer.statusCode() + ")");
                }
                unpack(in, folder, progress);
            }
        }
    }

    /** The file gets its name only when it is complete and right. */
    void unpack(InputStream packed, Path folder, LongConsumer progress) throws Exception {
        Files.createDirectories(folder);
        var part = Files.createTempFile(folder, file, ".part");
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(new GZIPInputStream(new Counting(packed, progress), 1 << 16), digest)) {
                Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sum)) {
                throw new IOException(file + " arrived damaged. Start again to fetch it once more");
            }
            Files.move(part, folder.resolve(file), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static final class Counting extends FilterInputStream {

        private final LongConsumer progress;
        private long count;

        Counting(InputStream in, LongConsumer progress) {
            super(in);
            this.progress = progress;
        }

        @Override
        public int read(byte[] to, int at, int length) throws IOException {
            int n = super.read(to, at, length);
            if (n > 0) {
                count += n;
                progress.accept(count);
            }
            return n;
        }
    }
}
