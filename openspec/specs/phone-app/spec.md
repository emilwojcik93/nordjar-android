# phone-app Specification

## Purpose

The streaming client for the phone that has the car as its external display.

## Requirements

### Requirement: One app
The app SHALL be a client for Rubylight, Apollo and Sunshine with the functions of Nightjar except its updater, and SHALL send its picture to the car by itself. No second app is needed.

#### Scenario: A game in the car
- **WHEN** the car is connected and the person starts a game
- **THEN** the stream begins on the car's screen, and the phone is the controller

### Requirement: The car goes and comes back
A short loss of the car SHALL NOT end the stream.

#### Scenario: The cable is out for some seconds
- **WHEN** the car is back in 30 seconds
- **THEN** the picture is in the car again, and the game went on

### Requirement: The settings of the car are on one screen
The card of the car MUST open the screen "Car", which MUST show the state of the car and each setting of the car.

#### Scenario: A tap on the card
- **WHEN** the person taps the card and not its switch
- **THEN** the screen "Car" opens

### Requirement: Off what the car cannot do
While the car switch is on, the app MUST NOT accept a touch on a setting of a technology that the car does not have.

#### Scenario: HDR with the car switch on
- **WHEN** the person opens the settings of the picture
- **THEN** HDR is off, cannot be switched on and says why

#### Scenario: The car switch is off
- **WHEN** the person switches the car link off
- **THEN** each setting has its stored value again

### Requirement: Beside Nightjar
The app SHALL have its own name, package, icon, logos and pairing, and SHALL NOT change an installed Nightjar.

#### Scenario: Both are installed
- **WHEN** the app is installed on a phone with Nightjar
- **THEN** both can be started, and each has its own computers

### Requirement: Controls on the phone in one touch
While the picture is on the car, the phone SHALL show the buttons "Pad", "Keyboard" and "Menu". "Pad" SHALL show the on-screen controller also while a real controller is connected. The buttons SHALL take no focus, so that a real keyboard or controller does not press them.

#### Scenario: A real controller is connected
- **WHEN** the person touches "Pad"
- **THEN** the on-screen controller is there, and both controllers are one player on the PC

### Requirement: Vibration follows the controller in use
During a stream in the car, the vibration of player 1 MUST go to the controller that the person used last: the phone for the on-screen controller, or the real controller.

#### Scenario: The on-screen controller beside a real one
- **WHEN** the person touches the on-screen controller and the PC sends a vibration
- **THEN** the phone vibrates and the real controller does not

#### Scenario: Back to the real controller
- **WHEN** the person presses a button of the real controller, or hides the on-screen one
- **THEN** a vibration that is on moves to the real controller

#### Scenario: Buttons during a vibration
- **WHEN** the person presses an on-screen button, custom button or stick while the phone vibrates for the game
- **THEN** the vibration goes on until the PC ends it

### Requirement: A new car needs an answer
The app MUST NOT send a picture to a car with an unknown token before the person allows it. A question SHALL end 120 seconds after its start at the latest, whatever the car sends.

#### Scenario: Nobody answers
- **WHEN** the car waits for 120 seconds
- **THEN** the phone refuses the car, and the next connection asks again

### Requirement: An allowed car has priority
A connection that only waits for the answer SHALL NOT keep an allowed car out.

#### Scenario: A stranger holds the place
- **WHEN** an unknown car waits and an allowed car connects
- **THEN** the phone closes the waiting connection and accepts the allowed car

### Requirement: Nobody holds the place
A car that nobody has answered SHALL hold the single place for 20 seconds at most. An allowed car SHALL get the place at once.

#### Scenario: A stranger waits
- **WHEN** an unknown car waits for 20 seconds
- **THEN** the phone closes its connection, the question stays, and another car can connect

### Requirement: Only a picture
The app SHALL refuse a connection that asks for no picture, and that connection SHALL NOT take the place of a car.

#### Scenario: The controller channel of the car
- **WHEN** HELLO asks for the controller but for no picture
- **THEN** the phone sends REFUSED

### Requirement: The choice of the video output
After the person chooses an output other than the car, the app SHALL NOT take the car by itself during this stream.

#### Scenario: Another display
- **WHEN** the person chooses a monitor in "Video output" while the car is connected
- **THEN** the stream goes to the monitor

### Requirement: Groups of numbers
The app SHALL let the person choose the groups of numbers for the phone and, separately, for the car. The car SHALL get at most three lines of at most 60 characters and at most 200 bytes, and `overlay` SHALL be the number of lines of the chosen groups.

#### Scenario: From the start
- **WHEN** the person chose nothing
- **THEN** the phone has all groups, and the car has "Stream and network" and "Car display" in two lines

#### Scenario: The split
- **WHEN** the person selects "Split"
- **THEN** the car has the game and the car display, and the phone has the stream, the sound and the delay

### Requirement: The settings of the live log
The app SHALL keep the live log off until the person switches it on. It SHALL never show the stored token, and the token SHALL be in no backup.

#### Scenario: A stored token
- **WHEN** the person opens the screen or the field "Token"
- **THEN** the screen says only "entered" or "none", and the field is empty

### Requirement: Questions and confirmations
The app SHALL ask each question until the person chooses an answer for it. "No questions" SHALL NOT change a question after which something is lost. The question before "While driving" SHALL stay.

#### Scenario: No car
- **WHEN** no car is connected
- **THEN** Nightjar asks its questions as before

### Requirement: The codec
With "Direct" the codec SHALL be H.264 and the row "Codec" SHALL NOT accept a touch. With "Through the phone" the app SHALL offer automatic, H.265, H.264 and AV1, and SHALL offer H.265 and AV1 only if the phone has a hardware decoder for them.

#### Scenario: A phone without an AV1 decoder
- **WHEN** the way is "Through the phone"
- **THEN** AV1 cannot be selected, and the row says why

### Requirement: Metrics in the log of the car
The app SHALL have the setting "Metrics in the log of the car", on from the start. Its row SHALL say that only numbers go into the log of the car app.

#### Scenario: The person switches it off
- **WHEN** the setting is off
- **THEN** the phone sends no METRICS

### Requirement: The sound goes to the car
With the setting "Sound: Car" the app SHALL send the sound of the stream to the car and SHALL play nothing on the phone.

#### Scenario: A game starts with a car connected
- **WHEN** a stream runs and the car is a display
- **THEN** the car gets AUDIO, and the phone is silent

#### Scenario: The person selects the phone
- **WHEN** the setting is "Phone or Bluetooth"
- **THEN** Android plays the sound, and the car gets no AUDIO

### Requirement: The best values from the start
Without a choice of the person the app SHALL ask the host for 30 pictures a second and stereo. The size SHALL be 748x856 if CAPS has `exact=good`, else 896x1024.

#### Scenario: A car that takes its exact place
- **WHEN** `exact` is `good`
- **THEN** the host is asked for 748x856 at 30

### Requirement: The car's shape
The app SHALL ask for picture sizes of the shape 7:8 only.

#### Scenario: An older car app names a landscape size
- **WHEN** CAPS has `sizes=896x1024,1280x720`
- **THEN** only 896x1024 is offered

### Requirement: The picture without a new encode
With the setting "Direct" the app SHALL forward each access unit of the host, and SHALL change only the SPS.

#### Scenario: The car asks for a whole picture
- **WHEN** WANT_KEY comes, or a picture had to be dropped
- **THEN** the app asks the host for a key picture and sends nothing until it comes

#### Scenario: The car cannot show the size
- **WHEN** CANNOT comes
- **THEN** the stream starts again with the next smaller size, and the person sees why

### Requirement: All settings on one screen
The screen "Car" SHALL have each setting of `CarSettings` with its present value, and SHALL list each size that the car accepts, with the rate that the car showed.

#### Scenario: More channels than the car plays
- **WHEN** the car plays 2 channels
- **THEN** 5.1 and 7.1 can be selected, with the note that the car mixes them down to stereo

#### Scenario: While the car moves
- **WHEN** the person switches "While driving" on
- **THEN** the app asks first, and says that the driver must not watch or play

### Requirement: The place of the numbers
With "Automatic" the app SHALL show the numbers on the phone while no on-screen controller, keyboard or other control needs the phone, and up to three short lines in the car otherwise.

#### Scenario: The on-screen controller comes up
- **WHEN** the person switches the on-screen controller on
- **THEN** the numbers leave the phone, and the car shows the lines under the picture

#### Scenario: Both
- **WHEN** the person selects "Phone and car"
- **THEN** the phone has the long text and the car has the short lines

### Requirement: A test without a computer
The screen "Car" SHALL have a test that sends a moving picture and a tone to the car, without a host.

#### Scenario: The test runs
- **WHEN** the person touches "Test picture and sound" and a car is connected
- **THEN** the car shows the picture and plays the tone, first left, then right, and the screen shows the numbers of the car

### Requirement: Nothing that the car cannot show or play
The app SHALL NOT ask the host for a technology that the car does not have: HDR, 10 bit, PyroWave, 4:4:4, more than 60 pictures a second, a variable rate, or a size that is not in CAPS. The settings of these technologies SHALL be off, SHALL NOT accept a touch, and SHALL say "The car screen cannot do this".

#### Scenario: HDR in the settings
- **WHEN** the person opens the settings of the picture
- **THEN** HDR is off and cannot be switched on, with the reason under it

#### Scenario: A setting from an older version
- **WHEN** HDR or 120 pictures a second was stored by an older version
- **THEN** the stream to the car uses 8 bit and the rate of `Plan`, and the stored value has no effect

#### Scenario: Decoder and display settings of the phone
- **WHEN** the picture goes directly to the car
- **THEN** settings that act only on the decoder or the display of the phone cannot be changed, and say why

### Requirement: The best sound that the car plays
The app SHALL offer automatic, 7.1, 5.1 and stereo, and SHALL begin with automatic: the most channels in CAPS. The link sends only PCM, so the app SHALL NOT offer a coded sound (Dolby Digital).

#### Scenario: The car takes no Dolby Digital
- **WHEN** CAPS has `sound_ac3=0` or no such line
- **THEN** the row "Dolby Digital" cannot be touched, and says that the car does not accept it

#### Scenario: The car takes Dolby Digital
- **WHEN** CAPS has `sound_ac3=1`
- **THEN** the row cannot be touched, and says that the link does not send it

### Requirement: Page "Available here"
The app SHALL list each technique with its state (available, not here, not known), its value and the recommended value, and SHALL change nothing before the person confirms.

#### Scenario: No computer was connected
- **WHEN** the person opens the page before the first stream
- **THEN** the techniques of the computer are "not known"

### Requirement: Delay measurement
The app SHALL have, in the group for developers, a screen that measures the delay of picture and sound from the phone to the car, in English.

#### Scenario: The camera sees nothing
- **WHEN** the check at the start finds no flash
- **THEN** the screen says that the camera does not see the flash, and no case runs

#### Scenario: The link is blocked
- **WHEN** the check at the start finds no flash and more than 30 % of its pictures did not arrive
- **THEN** the screen says that the link to the car is blocked, and no case runs

#### Scenario: The car has no switches
- **WHEN** CAPS has no `probe=1`
- **THEN** only the cases without a switch run, and the screen says so

### Requirement: Honest delay numbers
Each delay SHALL have its number of values and its uncertainty. A case that was not measured SHALL say so. The result SHALL say that the delay of the computer and of the internet is not in the numbers.

#### Scenario: A silent sound
- **WHEN** no click is heard in a case
- **THEN** the sound of this case is "not measured"

### Requirement: Recommendation of the delay measurement
The app SHALL mark cases that lose more than 2 % of the pictures or have gaps in the sound, and SHALL show the old and new values before it changes a setting.

#### Scenario: Apply
- **WHEN** the person presses "Apply in NordJar"
- **THEN** the app changes the settings only after a confirmation

### Requirement: The version
The version name SHALL be the version of NordJar, the same as the tag of the release without "v". The page about the app SHALL show the version of Nightjar. The version code SHALL grow with each release.

#### Scenario: An update
- **WHEN** a release has a higher version than the installed app
- **THEN** Android installs it as an update and keeps the data

### Requirement: English
Each text of the app SHALL be in English.

#### Scenario: A phone in another language
- **WHEN** the language of the phone is not English
- **THEN** the app and the lines on the car screen are in English

### Requirement: The recommended values include the sound delay
The page "Available here" SHALL list the sound delay with 60 ms as the recommended value, and "automatic" for the size SHALL name the size that it gives.

#### Scenario: An old value
- **WHEN** the stored sound delay is 200 ms and the person confirms the recommended values
- **THEN** the sound delay is 60 ms

### Requirement: Who ended a stream
The METRICS of an end SHALL say `by=person` if the person ended the stream.

#### Scenario: Leave
- **WHEN** the person chooses "Leave" in the menu
- **THEN** the end says `by=person`

### Requirement: The id of the install
The app SHALL make one id of 4 characters (0-9, A-F) at its first start, keep it, send it to the car as `phone_id` and write it into the first line of each log. It SHALL write the `car_id` of the car app into its log.

#### Scenario: The second start
- **WHEN** the app starts again
- **THEN** the id is the same and the number of the run is higher

### Requirement: The name for the PC
Where the protocol of the host takes a name, the app SHALL give "NordJar XXXX (car)" while a car is connected and "NordJar XXXX (phone)" otherwise, and SHALL NOT give the model of the phone.

#### Scenario: An update from an older version
- **WHEN** the app was paired before the update
- **THEN** the identity files are unchanged and no new pairing is necessary

### Requirement: Detailed log and copy
The app SHALL have "Detailed log", off from the start, which adds a line of numbers each second and sends `log_detail=1`, and "Copy log".

#### Scenario: An older car app
- **WHEN** the car app does not know `log_detail`
- **THEN** the stream works as before

### Requirement: The token at rest
The app SHALL store the token of the log server encrypted with a key of the Android Keystore.

#### Scenario: A token of an older version
- **WHEN** a plain token is stored
- **THEN** the app encrypts it at its first use and deletes the plain text
