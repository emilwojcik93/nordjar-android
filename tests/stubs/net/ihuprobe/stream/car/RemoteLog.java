package net.ihuprobe.stream.car;

/** The live log of the tests: keeps the lines. */
final class RemoteLog {
    static final java.util.List<String> lines = new java.util.ArrayList<>();

    static synchronized void line(String text) {
        lines.add(text);
    }
}
