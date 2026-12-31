package net.ihuprobe.stream.car;

/** The log of the tests: quiet. */
final class Journal {
    static void say(String text) {
    }

    static void error(String what, Throwable e) {
        System.out.println(what + ": " + e);
    }
}
