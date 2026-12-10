import java.io.IOException;
import java.io.RandomAccessFile;
import org.qardiocore.lab.PortableArchiveReader;

public final class ReaderSeekableRegression {
    private static final class Source implements PortableArchiveReader.SeekableSource {
        private final RandomAccessFile file;
        Source(String path) throws IOException { file = new RandomAccessFile(path, "r"); }
        public long size() throws IOException { return file.length(); }
        public int readAt(long position, byte[] buffer, int offset, int length) throws IOException { file.seek(position); return file.read(buffer, offset, length); }
        public void close() throws IOException { file.close(); }
    }
    public static void main(String[] args) throws Exception {
        try (PortableArchiveReader reader = PortableArchiveReader.open(new Source(args[0]))) {
            if (reader.entries().size() != 2 || reader.verification() != null) throw new AssertionError("unexpected initial state");
            String path = reader.entries().get(0).path;
            try (java.io.InputStream input = reader.openEntry(path)) { if (input.read() < 0) throw new AssertionError("empty selected entry"); }
            if (reader.verification() != null) throw new AssertionError("partial preview was marked verified");
            PortableArchiveReader.Verification verification = reader.verify(null);
            if (!verification.valid || !verification.portable() || verification.manifestSha256.length() != 64) throw new AssertionError("full verification failed");
            System.out.println("PASS seekable full verification; exact manifest SHA=" + verification.manifestSha256);
            System.out.println("PASS partial selected-entry close did not set full verification");
        }
    }
}
