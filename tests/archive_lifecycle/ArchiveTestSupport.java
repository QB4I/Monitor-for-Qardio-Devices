package org.qardiocore.lab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Guards temporary filesystem tests from owner data and arbitrary paths. */
public final class ArchiveTestSupport {
    private static final String MARKER = "synthetic-only-v1\n";
    private ArchiveTestSupport() {}

    public static Path requireMarkedRoot(String value) throws IOException {
        if(value==null)throw new IOException("Synthetic test root is required");
        Path root=Paths.get(value).toRealPath();
        Path parent=root.getParent();
        if(parent==null||!"archive-lifecycle-run".equals(parent.getFileName().toString())
                ||!root.getFileName().toString().startsWith("archive-lifecycle-"))
            throw new IOException("Refusing to use an unmarked filesystem test root");
        Path marker=root.resolve(".archive-lifecycle-test-root");
        if(!Files.isRegularFile(marker)||Files.size(marker)>64)
            throw new IOException("Synthetic test root marker is missing");
        if(!MARKER.equals(new String(Files.readAllBytes(marker),"UTF-8")))
            throw new IOException("Synthetic test root marker is invalid");
        return root;
    }

    public static Path child(Path root,String relative) throws IOException {
        Path target=root.resolve(relative).normalize();
        if(!target.startsWith(root)||target.equals(root))
            throw new IOException("Test path escapes its marked root");
        return target;
    }
}
