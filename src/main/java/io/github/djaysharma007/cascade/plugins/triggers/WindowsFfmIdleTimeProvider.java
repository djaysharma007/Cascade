package io.github.djaysharma007.cascade.plugins.triggers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/**
 * Windows user idle detection using the Java 25 Foreign Function and Memory (FFM) API.
 * Calls user32.dll!GetLastInputInfo and kernel32.dll!GetTickCount without native DLLs or JNI wrappers.
 */
public final class WindowsFfmIdleTimeProvider implements IdleTimeProvider {

    private static final Logger log = LoggerFactory.getLogger(WindowsFfmIdleTimeProvider.class);

    private static final StructLayout LASTINPUTINFO_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("cbSize"),
            ValueLayout.JAVA_INT.withName("dwTime")
    );

    private final MethodHandle getLastInputInfo;
    private final MethodHandle getTickCount;
    private final boolean available;

    public WindowsFfmIdleTimeProvider() {
        MethodHandle gl = null;
        MethodHandle gt = null;
        boolean ok = false;
        try {
            Linker linker = Linker.nativeLinker();
            SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
            SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32.dll", Arena.global());

            gl = linker.downcallHandle(
                    user32.find("GetLastInputInfo").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS)
            );
            gt = linker.downcallHandle(
                    kernel32.find("GetTickCount").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT)
            );
            ok = true;
        } catch (Throwable t) {
            log.debug("Windows FFM idle detection unavailable: {}", t.getMessage());
        }
        this.getLastInputInfo = gl;
        this.getTickCount = gt;
        this.available = ok;
    }

    @Override
    public long getIdleTimeMillis() {
        if (!available) {
            return 0L;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment plii = arena.allocate(LASTINPUTINFO_LAYOUT);
            plii.set(ValueLayout.JAVA_INT, 0, (int) LASTINPUTINFO_LAYOUT.byteSize());
            int res = (int) getLastInputInfo.invokeExact(plii);
            if (res != 0) {
                int lastInputTick = plii.get(ValueLayout.JAVA_INT, 4);
                int currentTick = (int) getTickCount.invokeExact();
                return Integer.toUnsignedLong(currentTick - lastInputTick);
            }
        } catch (Throwable t) {
            log.debug("Failed querying idle time via FFM: {}", t.getMessage());
        }
        return 0L;
    }
}
