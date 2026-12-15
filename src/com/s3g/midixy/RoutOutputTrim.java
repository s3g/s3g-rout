package com.s3g.midixy;

/** Jack presets are device settings. The published gain applies only to the playback stream. */
final class RoutOutputTrim {
    static final int MIN_DB = -24, MAX_DB = 12;

    enum Route { OTHER, JACK, LINE, USB }

    enum Profile {
        DEVICE("Device"), HEADPHONES("Headphones"), LINE_OUT("Line Out"), USB_AUDIO("USB Audio");

        final String label;
        Profile(String label) { this.label = label; }
    }

    enum Preset {
        HEADPHONES("Headphones", 0), LINE_OUT("Line Out", 12);

        final String label;
        final int defaultDb;
        Preset(String label, int defaultDb) {
            this.label = label;
            this.defaultDb = defaultDb;
        }
    }

    static final class Playback {
        static final Playback UNITY = new Playback(-1, 1f, 0);
        final int revision, highPass;
        final float gain;

        Playback(int revision, float gain, int highPass) {
            this.revision = revision;
            this.gain = gain;
            this.highPass = highPass;
        }
    }

    private Route route = Route.OTHER;
    private int device = -1, revision;
    private Preset preset = Preset.HEADPHONES;
    private final int[] trims = {Preset.HEADPHONES.defaultDb, Preset.LINE_OUT.defaultDb};
    private final int[] highPass = new int[Profile.values().length];
    private volatile Playback playback = new Playback(0, 1f, 0);

    boolean setRoute(Route next, int deviceId) {
        if (route == next && device == deviceId) return false;
        route = next;
        device = deviceId;
        revision++;
        preset = next == Route.LINE ? Preset.LINE_OUT : Preset.HEADPHONES;
        publish();
        return true;
    }

    boolean available() { return route == Route.JACK || route == Route.LINE; }
    boolean selectable() { return route == Route.JACK; }
    Preset preset() { return preset; }
    int effectiveDb() { return available() ? trims[preset.ordinal()] : 0; }
    Playback playback() { return playback; }
    int db(Preset choice) { return trims[choice.ordinal()]; }

    void select(Preset choice) {
        if (!selectable() || preset == choice) return;
        preset = choice;
        publish();
    }

    void setDb(Preset choice, int db) {
        trims[choice.ordinal()] = Math.max(MIN_DB, Math.min(MAX_DB, db));
        publish();
    }

    Profile profile() {
        if (route == Route.USB) return Profile.USB_AUDIO;
        if (!available()) return Profile.DEVICE;
        return preset == Preset.HEADPHONES ? Profile.HEADPHONES : Profile.LINE_OUT;
    }

    int highPass(Profile profile) { return highPass[profile.ordinal()]; }

    void setHighPass(Profile profile, int hz) {
        highPass[profile.ordinal()] = RoutHighPass.clamp(hz);
        publish();
    }

    private void publish() {
        playback = new Playback(revision, (float) Math.pow(10.0, effectiveDb() / 20.0), highPass(profile()));
    }
}
