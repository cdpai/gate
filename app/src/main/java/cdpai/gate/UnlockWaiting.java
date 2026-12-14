package cdpai.gate;

import module java.base;

/// The cdpgate that sits at its unlock box says so in a small file beside its passphrase file: its
/// pid and start time. `cdpgate reset-passphrase` closes exactly that process and no other one, even
/// with several cdpgates running (trials on other pipes), and a stale file (the process gone, or the
/// pid reused) names nobody.
public final class UnlockWaiting {

    public static Path file(Path passphraseStore) {
        return passphraseStore.resolveSibling("waiting-for-passphrase.pid");
    }

    public static void mark(Path passphraseStore) {
        var self = ProcessHandle.current();
        try { Files.writeString(file(passphraseStore), self.pid() + " " + start(self)); } catch (IOException ignored) {}
    }

    public static void clear(Path passphraseStore) {
        try { Files.deleteIfExists(file(passphraseStore)); } catch (IOException ignored) {}
    }

    public static Optional<ProcessHandle> process(Path passphraseStore) {
        try {
            var parts = Files.readString(file(passphraseStore)).trim().split(" ");
            return ProcessHandle.of(Long.parseLong(parts[0])).filter(ProcessHandle::isAlive)
                .filter(p -> parts.length > 1 && start(p) == Long.parseLong(parts[1]));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    static long start(ProcessHandle p) {
        return p.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
    }

    private UnlockWaiting() {}
}
