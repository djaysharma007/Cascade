package io.github.djaysharma007.cascade.plugins.triggers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Default system drive scanner inspecting File.listRoots() and java.nio.file.FileStore.
 */
public final class SystemDriveScanner implements DriveScanner {

    private static final Logger log = LoggerFactory.getLogger(SystemDriveScanner.class);

    @Override
    public List<DriveInfo> scanDrives() {
        List<DriveInfo> drives = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) {
            return drives;
        }

        for (File root : roots) {
            try {
                Path path = root.toPath();
                FileStore store = Files.getFileStore(path);
                String label = store.name();
                if (label == null || label.isBlank()) {
                    label = "Local Disk";
                }

                boolean removable = false;
                try {
                    Object remAttr = store.getAttribute("volume:isRemovable");
                    if (remAttr instanceof Boolean b) {
                        removable = b;
                    }
                } catch (Exception ignored) {}

                String type = removable ? "removable" : "fixed";
                long total = store.getTotalSpace();
                long usable = store.getUsableSpace();

                drives.add(new DriveInfo(root.getAbsolutePath(), label, type, total, usable));
            } catch (Exception e) {
                log.debug("Skipping unmounted or inaccessible drive root {}: {}", root, e.getMessage());
            }
        }
        return drives;
    }
}
