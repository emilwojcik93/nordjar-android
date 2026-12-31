// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** What feeds the car without a computer: the test of picture and sound, or the delay measurement. */
interface CarSource {
    /** START of the car. */
    void video();
    /** STOP of the car. */
    void pause();
    /** A key picture is wanted. */
    void key();
    void end();
}
