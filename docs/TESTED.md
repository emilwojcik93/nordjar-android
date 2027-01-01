# Tried

## Version 0.9.3

An Android phone on mobile data, a real Rubylight host and `tests/car.py` as the car over `adb forward`. It was not tried in a car.

- The menu of the stream shows the state of the stream ("30 fps, 40 ms, H.264") while the picture is on the car. The fault of 0.9.2 is gone.
- The desktop went to the pretend car for 97 seconds at 748x856: no picture lost, none dropped, sound without a gap, 35 to 41 ms to the host, 60 ms at one moment. The desktop did not move, so the host sent 2 pictures a second.
- The stream went on while another app was in front, and it ended with "Leave".

## Version 0.9.2

An Android phone on mobile data, a real Rubylight host and `tests/car.py` as the car over `adb forward`. It was not tried in a car.

- The update from 0.9.1 kept the pairing and the settings.
- The desktop went to the pretend car for 39 seconds at 748x856: no picture lost, none dropped, 36 to 38 ms to the host. The desktop did not move, so the host sent 2 pictures a second.
- The stream ended with "Leave".
- The menu of the stream still said "Stream starting". Version 0.9.3 repairs this.

## Version 0.9.1

Nightjar 8.3.0. An Android phone on mobile data, a real Rubylight host and `tests/car.py` as the car over `adb forward`. It was not tried in a car.

- The update from 0.9.0 kept the pairing and the settings.
- The desktop went to the pretend car for 64 seconds at 748x856: no picture lost, none dropped, sound without a gap, 36 to 44 ms to the host, 68 ms at one moment.
- The stream went on while another app was in front, and it ended with "Leave".

## Version 0.9.0

Version 0.9.0 passed the automatic tests. It was not tried in a car.

## Version 0.8.6

An Android phone, a real PC and `tests/car.py` as the car over `adb forward`. The update from 0.8.5 kept the pairing. The direct stream ran at 748x856. The live log reached the log server. The recommended values were shown and applied.

## Delay measurement

Only on a PC: tests of the calculation with made-up signals, a whole run against `tests/car.py` (with and without the switches), and tests of the screen with Robolectric. No phone camera, no microphone, no encoder of a phone and no car saw it.

## Version 0.8.0

An Android phone on mobile data, a real Rubylight host, and `tests/car.py` as the car over `adb forward`. No car with an IHU 3.0 saw this version yet.

| What | Result |
|---|---|
| Direct picture | 748x856, 29 to 30 pictures a second while the pointer moves, H.264 High, one reference frame, no reordering |
| Sound to the car | PCM stereo, 48 000 frames each second, not checked by ear |
| The car reads nothing for 2 seconds, four times | picture and sound are back in the first second, with at most two key pictures |
| Home button during a stream | picture and sound go on |
| The same car connects again while its old connection hangs | it takes over at once |
| On-screen controller | the numbers leave the phone, two lines go to the car. It comes back after it |
| "Through the phone" | H.265 from the host, H.264 to the car, 22 to 29 pictures a second |
| "Test picture and sound" | picture at 30 a second, a tone on six channels, no gap |
| Live log | reached a real tusd server. In a test on a PC no line was lost while the server was away for 5 seconds |

Not tried with 0.8.0: a car, touch that reaches a game, a phone call during a stream, the locked screen, a car that refuses a size, 5.1 and 7.1 from a real host, 60 pictures a second.

## Versions 0.6 and 0.7

These results are from version 0.6, with an Android phone, a real Rubylight host and a pretend car.
Version 0.7 was tried on a phone with a pretend car, without a stream: the display of 748x856 at 60 Hz, the question about a new car, and the refusal of a car that asks for the controls only.

| Input | Result |
|---|---|
| Bluetooth controller, real | 10 buttons, both triggers and both sticks arrive on the host, also after a new connection during the stream |
| A virtual twin of this controller | 14 of 14 buttons and directions, both triggers, both sticks. The Guide button was not pressed |
| Vibration, real controller | Both motors start and stop with the commands of the host. A person felt it |
| Vibration, on-screen controller | The phone vibrates, with and without a real controller beside it. The vibration moves between the two with use. It stays on while buttons are pressed (10.4 s with 6 presses) and ends with the command of the host. A person felt it |
| Bluetooth mouse, real | The pointer moves. A virtual twin: right click and wheel too |
| Bluetooth keyboard, real | The key events arrive at the phone. Text on the host was seen with a virtual twin only: letters, accented letters with AltGr, the Windows key |
| On-screen controller | 14 of 14 buttons and directions, with L3 and R3, both triggers, both sticks |
| Keyboard of the phone, touchpad | Text and pointer arrive |
