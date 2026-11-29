package io.github.djaysharma007.cascade.plugins.triggers;

import java.util.List;

/**
 * Abstraction for scanning system storage drives, allowing pluggable real and fake implementations for testing.
 */
public interface DriveScanner {

    record DriveInfo(String root, String volumeLabel, String driveType, long totalBytes, long usableBytes) {}

    List<DriveInfo> scanDrives();
}
