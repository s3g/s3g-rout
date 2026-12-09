package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;

/** Versioned, bounded codec for a ROUT scene. */
final class GestureScenes {
    private static final int MAGIC = 0x524f5554;
    private static final int SINGLE_BANK_VERSION = 11, MULTI_BANK_VERSION = 12;
    private static final int MAX_SAMPLES = GestureEngine.MAX_CAPTURE_MS / 8 + 2;

    static final class Scene {
        final GestureEngine.Take[] takes;
        final int zRange;
        final GestureGroupMotion.State[] groupMotions;
        final GestureEngine.GroupBlend[] groupBlends;
        final int activeBank;
        private final Scene[] banks;

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends) {
            this.takes = takes;
            this.zRange = zRange;
            this.groupMotions = groupMotions;
            this.groupBlends = groupBlends;
            this.activeBank = 0;
            this.banks = null;
        }

        private Scene(Scene[] banks, int activeBank) {
            Scene first = banks[0];
            this.takes = first.takes;
            this.zRange = first.zRange;
            this.groupMotions = first.groupMotions;
            this.groupBlends = first.groupBlends;
            this.banks = banks.clone();
            this.activeBank = activeBank;
        }

        static Scene withBanks(Scene[] banks, int activeBank) {
            if (activeBank == 0) {
                boolean single = true;
                for (int i = 1; i < banks.length; i++) single &= !banks[i].hasState();
                if (single) return banks[0];
            }
            return new Scene(banks, activeBank);
        }

        Scene bank(int index) {
            return banks == null ? (index == 0 ? this : null) : banks[index];
        }

        private boolean hasState() {
            for (GestureEngine.Take take : takes) if (take != null) return true;
            for (GestureGroupMotion.State motion : groupMotions) if (motion != null) return true;
            return false;
        }
    }

    static void write(DataOutputStream out, Scene scene) throws IOException {
        out.writeInt(MAGIC);
        if (scene.banks == null) {
            out.writeInt(SINGLE_BANK_VERSION);
            writeBank(out, scene);
        } else {
            out.writeInt(MULTI_BANK_VERSION);
            out.writeByte(scene.activeBank);
            for (Scene bank : scene.banks) writeBank(out, bank);
        }
    }

    private static void writeBank(DataOutputStream out, Scene scene) throws IOException {
        out.writeInt(scene.zRange);
        for (GestureEngine.Take take : scene.takes) {
            out.writeBoolean(take != null);
            if (take == null) continue;
            out.writeInt(take.duration);
            out.writeFloat(take.speed);
            out.writeByte(take.direction.ordinal());
            out.writeBoolean(take.retrigger);
            out.writeBoolean(take.playing);
            writePlacement(out, take.placement);
            out.writeInt(take.path.size());
            for (GestureEngine.Sample s : take.path) {
                out.writeInt(s.time);
                out.writeFloat(s.x);
                out.writeFloat(s.y);
                out.writeFloat(s.z);
                out.writeFloat(s.vx);
                out.writeFloat(s.vy);
            }
            writeControls(out, take.controls);
            writeControls(out, take.translation);
            out.writeByte(take.group);
            out.writeBoolean(take.groupPose != GestureEngine.Placement.IDENTITY);
            if (take.groupPose != GestureEngine.Placement.IDENTITY) writePlacement(out, take.groupPose);
        }
        for (GestureGroupMotion.State motion : scene.groupMotions) writeGroupMotion(out, motion);
        for (GestureEngine.GroupBlend blend : scene.groupBlends) {
            out.writeByte(blend == null ? GestureEngine.NO_LANE : blend.from);
            out.writeByte(blend == null ? GestureEngine.NO_LANE : blend.to);
            out.writeFloat(blend == null ? 0 : blend.amount);
        }
    }

    static Scene read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Unsupported scene format");
        int version = in.readInt();
        if (version < 1 || version > MULTI_BANK_VERSION) {
            throw new IOException("Unsupported scene format");
        }
        Scene result;
        if (version == MULTI_BANK_VERSION) {
            int activeBank = bounded(in.readUnsignedByte(), 0, GestureEngine.MIDI_BANKS - 1);
            Scene[] banks = new Scene[GestureEngine.MIDI_BANKS];
            for (int i = 0; i < banks.length; i++) banks[i] = readBank(in, SINGLE_BANK_VERSION);
            result = new Scene(banks, activeBank);
        } else {
            result = readBank(in, version);
        }
        if (in.read() != -1) throw new IOException("Unexpected scene data");
        return result;
    }

    private static Scene readBank(DataInputStream in, int version) throws IOException {
        int zRange = bounded(in.readInt(), 8, 120);
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        for (int i = 0; i < takes.length; i++) {
            if (!in.readBoolean()) continue;
            int duration = bounded(in.readInt(), 80, GestureEngine.MAX_CAPTURE_MS);
            float speed = bounded(in.readFloat(), .25f, 4f);
            GestureEngine.Direction[] directions = GestureEngine.Direction.values();
            GestureEngine.Direction direction = directions[bounded(in.readUnsignedByte(),
                    0, directions.length - 1)];
            boolean retrigger = in.readBoolean();
            boolean playing = in.readBoolean();
            GestureEngine.Placement pose = readPlacement(in, version);
            int count = bounded(in.readInt(), 1, MAX_SAMPLES);
            ArrayList<GestureEngine.Sample> path = new ArrayList<>(count);
            int lastTime = -1;
            for (int point = 0; point < count; point++) {
                int time = bounded(in.readInt(), lastTime + 1, point == 0 ? 0 : duration);
                path.add(new GestureEngine.Sample(time, bounded(in.readFloat(), 0, 1),
                        bounded(in.readFloat(), 0, 1), bounded(in.readFloat(), 0, 1),
                        bounded(in.readFloat(), -4096, 4096), bounded(in.readFloat(), -4096, 4096)));
                lastTime = time;
            }
            GestureAutomation.Take controls = version >= 2 ? readControls(in, version) : null;
            if (version == 4 && in.readBoolean()) {
                // Version 4 stored the live Scale/Angle randomizer before XY automation.
                bounded(in.readUnsignedByte(), 0, 2);
                bounded(in.readUnsignedByte(), 0, 2);
                bounded(in.readFloat(), 0, 1);
                bounded(in.readFloat(), 0, 1);
                bounded(in.readFloat(), 0, 1);
                in.readInt();
                in.readBoolean();
                readControls(in, version);
            }
            GestureAutomation.Take translation = version >= 4 ? readControls(in, version) : null;
            int group = GestureEngine.NO_GROUP;
            GestureEngine.Placement groupPose = GestureEngine.Placement.IDENTITY;
            if (version >= 5) {
                if (version <= 10) {
                    in.readFloat();
                    in.readInt();
                }
                if (version >= 10) {
                    group = bounded(in.readByte(), GestureEngine.NO_GROUP, GestureEngine.GROUPS - 1);
                } else if (in.readBoolean()) {
                    group = 0;
                }
                if (in.readBoolean()) groupPose = readPlacement(in, version);
            }
            takes[i] = new GestureEngine.Take(path, duration, speed, direction,
                    retrigger, pose, playing, controls, translation, groupPose, group);
        }
        GestureGroupMotion.State[] groupMotions = new GestureGroupMotion.State[GestureEngine.GROUPS];
        int groupCount = version >= 10 ? GestureEngine.GROUPS : version >= 6 ? 1 : 0;
        for (int i = 0; i < groupCount; i++) groupMotions[i] = readGroupMotion(in, version);
        GestureEngine.GroupBlend[] groupBlends = new GestureEngine.GroupBlend[GestureEngine.GROUPS];
        if (version >= 11) {
            for (int i = 0; i < groupBlends.length; i++) {
                int from = bounded(in.readByte(), GestureEngine.NO_LANE, GestureEngine.LANES - 1);
                int to = bounded(in.readByte(), GestureEngine.NO_LANE, GestureEngine.LANES - 1);
                groupBlends[i] = new GestureEngine.GroupBlend(from, to, bounded(in.readFloat(), 0, 1));
            }
        }
        return new Scene(takes, zRange, groupMotions, groupBlends);
    }

    private static void writeGroupMotion(DataOutputStream out, GestureGroupMotion.State motion)
            throws IOException {
        out.writeBoolean(motion != null);
        if (motion == null) return;
        out.writeFloat(motion.pivotX);
        out.writeFloat(motion.pivotY);
        writeControls(out, motion.translation);
        writeControls(out, motion.shape);
    }

    private static GestureGroupMotion.State readGroupMotion(DataInputStream in, int version)
            throws IOException {
        if (!in.readBoolean()) return null;
        float x = bounded(in.readFloat(), 0, 1), y = bounded(in.readFloat(), 0, 1);
        GestureAutomation.Take translation = readControls(in, version);
        GestureAutomation.Take shape = readControls(in, version);
        if (translation == null || shape == null || translation.duration != shape.duration
                || translation.playing != shape.playing || translation.speed != shape.speed
                || translation.direction != shape.direction) {
            throw new IOException("Invalid group motion");
        }
        return new GestureGroupMotion.State(x, y, translation, shape);
    }

    private static void writePlacement(DataOutputStream out, GestureEngine.Placement p) throws IOException {
        out.writeFloat(p.dx);
        out.writeFloat(p.dy);
        out.writeFloat(p.scale);
        out.writeFloat(p.angle);
        out.writeFloat(p.zGain);
        out.writeFloat(p.zLow);
        out.writeFloat(p.zHigh);
    }

    private static GestureEngine.Placement readPlacement(DataInputStream in, int version)
            throws IOException {
        float dx = bounded(in.readFloat(), -2, 2), dy = bounded(in.readFloat(), -2, 2);
        float scale = bounded(in.readFloat(), .125f, 4), angle = bounded(in.readFloat(), -4, 4);
        float gain = bounded(in.readFloat(), 0, 4);
        float low = 0, high = 1;
        if (version >= 7) {
            low = bounded(in.readFloat(), 0, .999f);
            high = bounded(in.readFloat(), low + .001f, 1);
        }
        return new GestureEngine.Placement(dx, dy, scale, angle, gain, low, high);
    }

    private static void writeControls(DataOutputStream out, GestureAutomation.Take take)
            throws IOException {
        out.writeBoolean(take != null);
        if (take == null) return;
        out.writeBoolean(take.playing);
        out.writeFloat(take.speed);
        out.writeByte(take.direction.ordinal());
        out.writeInt(take.duration);
        out.writeInt(take.points.size());
        for (GestureAutomation.Point point : take.points) {
            out.writeInt(point.time);
            out.writeFloat(point.first);
            out.writeFloat(point.second);
        }
    }

    private static GestureAutomation.Take readControls(DataInputStream in, int version) throws IOException {
        if (!in.readBoolean()) return null;
        boolean playing = in.readBoolean();
        float speed = version >= 8 ? bounded(in.readFloat(), .25f, 4) : 1;
        GestureEngine.Direction direction = GestureEngine.Direction.FORWARD;
        if (version >= 9) {
            GestureEngine.Direction[] directions = GestureEngine.Direction.values();
            direction = directions[bounded(in.readUnsignedByte(), 0, directions.length - 1)];
        }
        int duration = bounded(in.readInt(), GestureAutomation.MIN_MS, GestureAutomation.MAX_MS);
        int lastPhase = version >= 3 ? duration + GestureAutomation.SEAM_MS - 1 : duration;
        int count = bounded(in.readInt(), 2, lastPhase + 1);
        ArrayList<GestureAutomation.Point> points = new ArrayList<>(count);
        int lastTime = -1;
        for (int i = 0; i < count; i++) {
            int time = bounded(in.readInt(), lastTime + 1, i == 0 ? 0 : lastPhase);
            points.add(new GestureAutomation.Point(time, bounded(in.readFloat(), -4, 4),
                    bounded(in.readFloat(), -1_000_000, 1_000_000)));
            lastTime = time;
        }
        if (lastTime < duration) throw new IOException("Invalid control loop duration");
        return new GestureAutomation.Take(points, duration, playing, speed, direction);
    }

    private static int bounded(int value, int min, int max) throws IOException {
        if (value < min || value > max) throw new IOException("Invalid scene value");
        return value;
    }

    private static float bounded(float value, float min, float max) throws IOException {
        if (!(value >= min && value <= max)) throw new IOException("Invalid scene value");
        return value;
    }
}
