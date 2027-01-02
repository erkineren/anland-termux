package com.anland.termux;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Something Android knows and the desktop wants to show, as JSON in a file that is always complete. The desktop reads it
 * every few seconds. Asking the commands of Termux:API instead starts an Android process each time, a third of a second
 * of a core.
 */
final class StateFile {
    private final File file;
    private String written = "";

    StateFile(String name) {
        file = new File("/data/data/com.termux/files/usr/var/run/" + name);
    }

    synchronized void write(String state) {
        if (state.equals(written) && file.exists()) return;
        File next = new File(file.getPath() + ".new");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(state.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (next.renameTo(file)) written = state;
    }

    /** Nobody keeps it current any more. */
    synchronized void delete() {
        file.delete();
        written = "";
    }
}
