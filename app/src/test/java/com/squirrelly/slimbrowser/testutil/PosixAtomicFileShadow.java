package com.squirrelly.slimbrowser.testutil;

import android.util.AtomicFile;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Android rename replaces an existing file; Windows File.renameTo in android-all does not. */
@Implements(AtomicFile.class)
public class PosixAtomicFileShadow {
    @Implementation(minSdk = 29)
    protected static void rename(File source, File target) throws IOException {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }
}
