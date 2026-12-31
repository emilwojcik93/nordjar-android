// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** All settings of the car. They are kept in the phone only; the car gets its part as the message SETTINGS. */
public final class CarSettings {
    /** Where the numbers are. AUTO: on the phone, and in the car while an on-screen controller or keyboard needs the phone. */
    public static final String AUTO = "auto";
    public static final String PHONE = "phone";
    public static final String CAR = "car";
    public static final String BOTH = "both";
    public static final String OFF = "off";

    private final SharedPreferences p;

    private final Context context;

    public CarSettings(Context context) {
        this.context = context.getApplicationContext();
        p = this.context.getSharedPreferences("car", Context.MODE_PRIVATE);
    }

    /** For listeners and for the screen of the settings. The keys are those of the methods below. */
    public SharedPreferences preferences() {
        return p;
    }

    // ---- picture ----
    /** "auto" or "896x1024". A landscape size of an older version counts as "auto". */
    public String size() {
        String size = p.getString("size", AUTO);
        int[] s = Caps.size(size);
        return s != null && Sizes.game(s[0], s[1]) ? size : AUTO;
    }
    /** 0 automatic, 30 or 60. */
    public int fps() { return p.getInt("rate", 0); }
    /** 0 automatic, else kbit/s. */
    public int kbps() { return p.getInt("kbps", 0); }
    /** True: the picture of the host goes to the car as it came. False: the phone decodes it and encodes it again. */
    public boolean direct() { return p.getBoolean("direct", true); }
    /** "whole", "some", "fill" or "stretch". */
    public String fit() { return p.getString("fit", "whole"); }

    /**
     * The codec between the computer and the phone: "auto", "h265", "h264" or "av1". The direct way is always "h264".
     * A stored codec that this phone cannot decode in hardware counts as "auto".
     */
    public String codec() {
        if (direct()) {
            return "h264";
        }
        String codec = p.getString("codec", AUTO);
        if (codec.equals("h265") && !hardwareDecoder(MediaFormats.H265)
                || codec.equals("av1") && !hardwareDecoder(MediaFormats.AV1)) {
            return AUTO;
        }
        return codec;
    }

    /** The video types for {@link #hardwareDecoder}. */
    public static final class MediaFormats {
        public static final String H265 = "video/hevc";
        public static final String AV1 = "video/av01";
    }

    public static boolean hardwareDecoder(String type) {
        for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (codec.isEncoder() || !Arrays.asList(codec.getSupportedTypes()).contains(type)) {
                continue;
            }
            if (Build.VERSION.SDK_INT >= 29 ? codec.isHardwareAccelerated()
                    : !codec.getName().startsWith("OMX.google.") && !codec.getName().startsWith("c2.android.")) {
                return true;
            }
        }
        return false;
    }

    /** Even pictures: the car holds each picture for EVEN_MS, for 50 ms more delay. */
    public boolean even() { return p.getBoolean("even", false); }
    static final int EVEN_MS = 50;

    // ---- sound ----
    /** CAR: over the cable, with the picture. PHONE: as Android plays it, also over Bluetooth. */
    public String sound() { return p.getString("sound", CAR); }
    /** 0 automatic (as many as the car plays), 2, 6 or 8. */
    public int channels() { return p.getInt("channels", 0); }
    /** The sound that may wait in the car, in ms: 40, 60, 100 or 200. */
    public int soundDelay() { return p.getInt("soundDelay", 60); }
    /** Silent while the navigation of Android Auto+ speaks. */
    public boolean hush() { return p.getBoolean("hush", true); }

    // ---- numbers ----
    public String statistics() { return p.getString("statistics", AUTO); }
    /** The groups of numbers on the phone: constants of {@link CarStatistics}. */
    public Set<String> phoneGroups() { return groups("phoneGroups", "game,stream,display,sound,delay"); }
    /** The groups of numbers in the car. */
    public Set<String> carGroups() { return groups("carGroups", "stream,display"); }
    /** Numbers go into the log of the car app (METRICS). On from the start. */
    public boolean metrics() { return p.getBoolean("metrics", true); }

    private Set<String> groups(String key, String otherwise) {
        Set<String> groups = new LinkedHashSet<>(Arrays.asList(p.getString(key, otherwise).split(",")));
        groups.remove("");
        return groups;
    }

    // ---- questions ----
    /** Each value is "ask" until the person chose another one. */
    public static final String ASK = "ask";
    /** The answer that is given by itself (keys "afterCrash" and "q..."). */
    public static final String GO = "go";
    public static final String PARKED = "parked";
    public static final String USB = "usb";
    public static final String ALWAYS = "always";
    /** Nightjar's own questions that lose nothing: another device plays the game, disconnect, Xbox rumble. */
    static final String ELSEWHERE = "qElsewhere";
    static final String DISCONNECT = "qDisconnect";
    static final String RUMBLE = "qRumble";
    /** Nightjar's own questions that can lose something: another game is closed, the game is closed. */
    static final String OTHER_GAME = "qOtherGame";
    static final String CLOSE = "qClose";

    /** The car does not say whether it stands: "ask" in the car, or take it as "parked". */
    public String ifUnknown() { return p.getString("ifUnknown", ASK); }
    /** After a start in the car that failed: "ask" or "go". */
    public String afterCrash() { return p.getString("afterCrash", ASK); }
    /** A car that was not allowed before: "ask", "usb" (allowed over the USB cable) or "always". */
    public String newCar() { return p.getString("newCar", ASK); }
    /** True if the question with this key is answered by itself. */
    public boolean goes(String key) { return GO.equals(p.getString(key, ASK)); }

    /** "No questions": every question that loses nothing, at once. A new car is then allowed over the cable only. */
    void askNothing(boolean nothing) {
        p.edit().putString("ifUnknown", nothing ? PARKED : ASK).putString("afterCrash", nothing ? GO : ASK)
                .putString("newCar", nothing ? USB : ASK).putString(ELSEWHERE, nothing ? GO : ASK)
                .putString(DISCONNECT, nothing ? GO : ASK).putString(RUMBLE, nothing ? GO : ASK).apply();
    }

    /** How many of the questions of {@link #askNothing} are not asked: 0 to 6. */
    int notAsked() {
        int n = 0;
        for (boolean one : new boolean[] {!ifUnknown().equals(ASK), !afterCrash().equals(ASK), !newCar().equals(ASK),
                goes(ELSEWHERE), goes(DISCONNECT), goes(RUMBLE)}) {
            n += one ? 1 : 0;
        }
        return n;
    }

    // ---- for the developer ----
    /** The live log to a server of the person. Off from the start. */
    public boolean remoteLog() { return p.getBoolean("remoteLog", false); }
    /** A host name, without "https://". */
    public String remoteLogServer() { return p.getString("remoteLogServer", ""); }
    /** A secret: never in a text, a log or a report. These preferences are in no backup. */
    public String remoteLogToken() { return SecretToken.read(p); }
    /** More lines in the log of the phone and of the car. Off from the start. */
    public boolean detailedLog() { return p.getBoolean("detailedLog", false); }

    // ---- the car ----
    /** The picture stays while the car moves. Off from the start; the screen asks before it is switched on. */
    public boolean driving() { return p.getBoolean("driving", false); }
    /** What a finger on the screen of the car does: "touch", "mouse" or "off". */
    public String touch() { return p.getString("touch", "touch"); }

    /** The last CAPS of the car that was connected last, so that the settings show its sizes also without the car. */
    public Caps caps() { return Caps.read(p.getString("caps", "")); }
    public void keepCaps(String text) { p.edit().putString("caps", text).apply(); }

    /** What the computer of the last stream to the car can do, as Techniques reads it; empty while none was there. */
    String host() { return p.getString("pc", ""); }
    public void keepHost(String text) { p.edit().putString("pc", text).apply(); }

    /** The computer of the last stream to the car, for its own choices in Nightjar. Never logged. */
    String pcId() { return p.getString("pcId", null); }
    public void keepPcId(String id) { p.edit().putString("pcId", id).apply(); }
    /** Error correction and patience of a car stream as chosen on the page "Supported here"; null: not chosen. */
    public String fec() { return p.getString("fec", null); }
    public String grace() { return p.getString("grace", null); }

    public Plan plan() { return Plan.of(caps(), size(), fps(), channels()); }

    /** True: the numbers belong into the strip under the picture in the car. phoneTaken: an on-screen controller or keyboard is up. */
    public boolean numbersInCar(boolean phoneTaken) {
        String s = statistics();
        return s.equals(CAR) || s.equals(BOTH) || (s.equals(AUTO) && phoneTaken);
    }

    public boolean numbersOnPhone(boolean phoneTaken) {
        String s = statistics();
        return s.equals(PHONE) || s.equals(BOTH) || (s.equals(AUTO) && !phoneTaken);
    }

    /** The message SETTINGS. */
    public String message(boolean phoneTaken) {
        return "driving=" + (driving() ? 1 : 0) + "\nhush=" + (hush() ? 1 : 0) + "\nfit=" + fit()
                + "\nsound_delay=" + soundDelay() + "\noverlay=" + (numbersInCar(phoneTaken) ? CarStatistics.lines(carGroups()) : 0)
                + "\ntouch=" + (touch().equals(OFF) ? 0 : 1) + "\nlog=" + (remoteLog() ? 1 : 0)
                + "\nlog_detail=" + (detailedLog() ? 1 : 0) + "\nphone_id=" + Install.id(context)
                + "\nif_unknown=" + ifUnknown() + "\nafter_crash=" + afterCrash() + "\n"
                + (caps().atLeast(Caps.EVEN_APP)
                // Not in a delay measurement: it would measure the wait.
                ? "film_buffer=" + (even() && !(CarService.test instanceof DelayRun) ? EVEN_MS : 0) + "\n" : "");
    }
}
