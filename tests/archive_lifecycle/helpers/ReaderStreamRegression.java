import java.io.FileInputStream;
import org.qardiocore.lab.PortableArchiveReader;

public final class ReaderStreamRegression {
    private static int passed;
    private static void expectValid(String label, String path) throws Exception {
        try (PortableArchiveReader reader = PortableArchiveReader.scan(() -> new FileInputStream(path), null)) {
            if (!reader.verification().valid) throw new AssertionError(label + " was not valid");
            System.out.println("PASS valid " + label + " entries=" + reader.entries().size()); passed++;
        }
    }
    private static void expectRejected(String label, String path) throws Exception {
        try (PortableArchiveReader reader = PortableArchiveReader.scan(() -> new FileInputStream(path), null)) {
            if (reader.verification().valid) throw new AssertionError(label + " was accepted");
            throw new AssertionError(label + " returned an invalid verification instead of failing closed");
        } catch (java.io.IOException expected) {
            System.out.println("PASS rejected " + label + " reason=" + expected.getMessage()); passed++;
        }
    }
    public static void main(String[] args) throws Exception {
        String root = args[0];
        expectValid("writer tiny", root + "/tiny.zip");
        expectRejected("central local-offset mismatch", root + "/central-offset-mismatch.zip");
        expectRejected("truncated before central directory", root + "/truncated-no-central.zip");
        expectRejected("unsafe traversal", root + "/adversarial/traversal.zip");
        expectRejected("absolute path", root + "/adversarial/absolute.zip");
        expectRejected("backslash path", root + "/adversarial/backslash.zip");
        expectRejected("duplicate path", root + "/adversarial/duplicate.zip");
        expectRejected("case-colliding path", root + "/adversarial/case-collision.zip");
        expectRejected("symlink entry", root + "/adversarial/symlink.zip");
        expectRejected("local/central name mismatch", root + "/adversarial/local-name-mismatch.zip");
        System.out.println("TOTAL_PASS=" + passed);
    }
}
