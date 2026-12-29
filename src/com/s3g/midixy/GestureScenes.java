package com.s3g.midixy;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;

/** Versioned, bounded codec for a ROUT scene. */
final class GestureScenes {
    private static final int MAGIC = 0x524f5554;
    private static final int SINGLE_BANK_VERSION = 11, MULTI_BANK_VERSION = 12;
    private static final int LEGACY_PERCUSSION = 13, PERCUSSION_VERSION = 14, EFFECTS_VERSION = 15, MIXER_VERSION = 16;
    private static final int ADSR_VERSION = 17, FULL_DRUM_VERSION = 18, NOTE_BANK_VERSION = 19;
    private static final int SYNTH_TIMING_VERSION = 20, SYNTH_CELLS_VERSION = 21, SYNTH_PATCH_VERSION = 22;
    private static final int SYNTH_KEYS_VERSION = 23, TIMED_KEYS_VERSION = 24, FULL_FIELD_VERSION = 25;
    private static final int MIXER_EQ_VERSION = 26, EQ_FREQUENCY_VERSION = 27;
    private static final int MODULATION_VERSION = 28, SYNTH_EFFECT_VERSION = 29, ATTACK_CURVE_VERSION = 30;
    private static final int BANK_MUTE_VERSION = 31, SLICER_CLIP_VERSION = 32, SLICE_EDIT_VERSION = 33, SAMPLE_ENGINE_VERSION = 34, SAMPLE_CONTOUR_VERSION = 35;
    private static final int ENGINE_CLIP_VERSION = 36, PHRASE_VERSION = 37, WEIGHTED_BRUSH_VERSION = 38, SAMPLE_PLAYBACK_VERSION = 39;
    private static final int PHYSICAL_VERSION = 40, MEDIUM_LINK_VERSION = 41;
    private static final int MAX_SAMPLES = GestureEngine.MAX_CAPTURE_MS / 8 + 2;

    private static final int BANK_GROUP_VERSION = 42, GROUP_MUTE_VERSION = 43, SYNTH_DUCK_VERSION = 44;
    private static final int FX_SCOPE_VERSION = 45, LEAD_VERSION = 46, PERC_LINK_VERSION = 47;
    private static final int LONG_PERC_LINK_VERSION = 48, STRIKE_SAMPLE_VERSION = 49, SAMPLE_PROCESS_VERSION = 50, SAMPLE_CELL_VERSION = 51, SYNTH_SAMPLE_VERSION = 52, FORMANT_VERSION = 53, TRACE_VERSION = 54, INSERT_VERSION = 55, FILTER_INSERT_VERSION = 56;

    static final class Scene {
        final RoutBankGroups groups;
        final GestureEngine.Take[] takes;
        final int zRange;
        final GestureGroupMotion.State[] groupMotions;
        final GestureEngine.GroupBlend[] groupBlends;
        final int activeBank, bpm, master;
        final RoutPercussion percussion;
        final RoutSynth synth;
        final RoutPercussionMix.Settings effects;
        final RoutModulation.Config modulation;
        final boolean muted;
        final RoutParameterClips clips;
        final RoutSceneChain.Phrase phrase;
        private final Scene[] banks;

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends) {
            this(takes, zRange, groupMotions, groupBlends, null);
        }

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion) {
            this(takes, zRange, groupMotions, groupBlends, percussion, null);
        }

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion, RoutSynth synth) {
            this(takes, zRange, groupMotions, groupBlends, percussion, synth, RoutModulation.Config.DEFAULT);
        }

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion, RoutSynth synth,
              RoutModulation.Config modulation) {
            this(takes, zRange, groupMotions, groupBlends, percussion, synth, modulation, false);
        }

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion, RoutSynth synth,
              RoutModulation.Config modulation, boolean muted) {
            this(takes, zRange, groupMotions, groupBlends, percussion, synth, modulation, muted, new RoutParameterClips());
        }

        Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
              GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion, RoutSynth synth,
              RoutModulation.Config modulation, boolean muted, RoutParameterClips clips) {
            this(takes, zRange, groupMotions, groupBlends, percussion, synth,
                    RoutPercussion.DEFAULT_BPM, 100, RoutPercussionMix.Settings.DEFAULT, modulation, muted, clips);
        }

        private Scene(GestureEngine.Take[] takes, int zRange, GestureGroupMotion.State[] groupMotions,
                      GestureEngine.GroupBlend[] groupBlends, RoutPercussion percussion, RoutSynth synth,
                      int bpm, int master,
                      RoutPercussionMix.Settings effects, RoutModulation.Config modulation, boolean muted,
                      RoutParameterClips clips) {
            this.groups = RoutBankGroups.DIRECT;
            this.phrase = RoutSceneChain.Phrase.AUTO;
            this.modulation = modulation;
            this.muted = muted;
            this.clips = clips.copy();
            this.takes = takes;
            this.percussion = percussion == null ? null : percussion.copy();
            this.synth = synth == null ? null : synth.copy();
            this.bpm = bpm;
            this.master = master;
            this.effects = effects;
            this.zRange = zRange;
            this.groupMotions = groupMotions;
            this.groupBlends = groupBlends;
            this.activeBank = 0;
            this.banks = null;
        }

        private Scene(Scene[] banks, int activeBank, int bpm, int master, RoutPercussionMix.Settings effects) {
            this.groups = RoutBankGroups.DIRECT;
            this.phrase = RoutSceneChain.Phrase.AUTO;
            this.bpm = bpm;
            this.master = master;
            this.effects = effects;
            Scene first = banks[0];
            this.takes = first.takes;
            this.percussion = first.percussion;
            this.synth = first.synth;
            this.modulation = first.modulation;
            this.muted = first.muted;
            this.clips = first.clips;
            this.zRange = first.zRange;
            this.groupMotions = first.groupMotions;
            this.groupBlends = first.groupBlends;
            this.banks = banks.clone();
            this.activeBank = activeBank;
        }

        private Scene(Scene scene, RoutSceneChain.Phrase phrase, RoutBankGroups groups) {
            this.groups = groups;
            this.phrase = phrase;
            this.takes = scene.takes;
            this.zRange = scene.zRange;
            this.groupMotions = scene.groupMotions;
            this.groupBlends = scene.groupBlends;
            this.activeBank = scene.activeBank;
            this.bpm = scene.bpm;
            this.master = scene.master;
            this.percussion = scene.percussion;
            this.synth = scene.synth;
            this.effects = scene.effects;
            this.modulation = scene.modulation;
            this.muted = scene.muted;
            this.clips = scene.clips;
            this.banks = scene.banks;
        }

        Scene withGroups(RoutBankGroups setting) {
            return groups.same(setting) ? this : new Scene(this, phrase, setting);
        }

        Scene withPhrase(RoutSceneChain.Phrase setting) {
            return phrase.setting() == setting.setting() ? this : new Scene(this, setting, groups);
        }

        static Scene withBanks(Scene[] banks, int activeBank) {
            return withBanks(banks, activeBank, RoutPercussion.DEFAULT_BPM, 100);
        }

        static Scene withBanks(Scene[] banks, int activeBank, int bpm, int master) {
            return withBanks(banks, activeBank, bpm, master, RoutPercussionMix.Settings.DEFAULT);
        }

        static Scene withBanks(Scene[] banks, int activeBank, int bpm, int master,
                               RoutPercussionMix.Settings effects) {
            if (activeBank == 0) {
                boolean single = true;
                for (int i = 1; i < banks.length; i++) single &= !banks[i].hasState();
                if (single) {
                    Scene first = banks[0];
                    return new Scene(first.takes, first.zRange, first.groupMotions,
                            first.groupBlends, first.percussion, first.synth, bpm, master, effects,
                            first.modulation, first.muted, first.clips);
                }
            }
            return new Scene(banks, activeBank, bpm, master, effects);
        }

        Scene bank(int index) {
            return banks == null ? (index == 0 ? this : null) : banks[index];
        }

        static boolean sameBankEdit(Scene a, Scene b) {
            if (a == b) return true;
            if (a == null || b == null) return !(a == null ? b : a).hasState();
            if (a.percussion != b.percussion && (a.percussion == null || !a.percussion.sameSettings(b.percussion))) {
                return false;
            }
            if (a.muted != b.muted || !a.modulation.equals(b.modulation) || !a.clips.same(b.clips)) return false;
            if (a.synth != b.synth && (a.synth == null || !a.synth.sameSettings(b.synth))) return false;
            for (int i = 0; i < a.takes.length; i++) {
                if (!GestureEngine.Take.sameEdit(a.takes[i], b.takes[i])) return false;
            }
            for (int i = 0; i < a.groupMotions.length; i++) {
                if (!GestureEngine.sameMotion(a.groupMotions[i], b.groupMotions[i])
                        || !GestureEngine.sameBlend(a.groupBlends[i], b.groupBlends[i])) return false;
            }
            return true;
        }

        boolean sameEdit(Scene other) {
            if (!groups.same(other.groups) || zRange != other.zRange || bpm != other.bpm || master != other.master || effects != other.effects
                    || phrase.setting() != other.phrase.setting()) {
                return false;
            }
            for (int bank = 0; bank < GestureEngine.MIDI_BANKS; bank++) {
                if (!sameBankEdit(bank(bank), other.bank(bank))) return false;
            }
            return true;
        }

        private boolean hasState() {
            if (muted || clips.hasState() || percussion != null || synth != null || !modulation.equals(RoutModulation.Config.DEFAULT)) return true;
            for (GestureEngine.Take take : takes) if (take != null) return true;
            for (GestureGroupMotion.State motion : groupMotions) if (motion != null) return true;
            return false;
        }
    }

    static void write(DataOutputStream out, Scene scene) throws IOException { write(out, scene, null); }

    static void write(DataOutputStream out, Scene scene, RoutSliceSample.Portable portable) throws IOException {
        out.writeInt(MAGIC);
        Scene[] banks = scene.banks == null ? new Scene[] {scene} : scene.banks;
        boolean percussion = scene.bpm != RoutPercussion.DEFAULT_BPM || scene.master != 100
                || scene.effects != RoutPercussionMix.Settings.DEFAULT;
        boolean noteBanks = false, synthBanks = false, timedKeys = false;
        boolean mixerEq = false, eqFrequency = false, modulation = false, synthEffects = false;
        boolean attackCurves = false, bankMute = false, slicerClip = false, extended = false, weightedBrush = false;
        boolean samplePlayback = false, physical = false, mediumLinked = false, synthDuck = false;
        boolean cellSamples = false, strikeSamples = false, leadVoices = false, percLinks = false, longPercLinks = false;
        for (Scene bank : banks) {
            strikeSamples |= bank.clips.hasStrikeSamples();
            leadVoices |= bank.clips.hasClubSound();
            percussion |= bank.percussion != null;
            slicerClip |= bank.clips.hasState() || bank.percussion != null && bank.percussion.sampler.hasState();
            bankMute |= bank.muted;
            extended |= bank.clips.hasSound();
            physical |= bank.clips.hasPhysicalSound();
            weightedBrush |= bank.clips.hasWeightedBrush();
            samplePlayback |= bank.clips.hasSamplePlayback();
            modulation |= !bank.modulation.equals(RoutModulation.Config.DEFAULT);
            synthBanks |= bank.synth != null;
            noteBanks |= bank.percussion != null && bank.percussion.hasMidiSettings();
            if (bank.percussion != null) {
                strikeSamples |= bank.percussion.sampler.hasStrikeSettings();
                cellSamples |= bank.percussion.sampler.hasCellLayout();
                mediumLinked |= bank.percussion.mediumLinked;
                weightedBrush |= bank.percussion.sampler.hasWeightedBrush();
                samplePlayback |= bank.percussion.sampler.hasPlayback();
                attackCurves |= hasAttackCurves(bank.percussion.patches);
                for (RoutDrumPatch patch : bank.percussion.patches) {
                    extended |= patch.hasMembraneHighPass();
                    physical |= patch.hasPhysicalSettings();
                }
                mixerEq |= hasEq(bank.percussion.equalizers);
                eqFrequency |= hasEqFrequency(bank.percussion.equalizers);
            }
            if (bank.synth != null) {
                for (RoutPercLink link : bank.synth.links) {
                    if (link.source < 0) continue;
                    percLinks = true;
                    longPercLinks |= !RoutPercLink.legacyCycles(link.cycles);
                }
                attackCurves |= hasAttackCurves(bank.synth.patches);
                for (RoutDrumPatch patch : bank.synth.patches) {
                    if (patch == null) continue;
                    physical |= patch.hasPhysicalSettings();
                    leadVoices |= patch.needsLeadFormat();
                }
                synthEffects |= bank.synth.hasBankEffects();
                for (int key : bank.synth.duckKeys) synthDuck |= key != 0;
                mixerEq |= hasEq(bank.synth.equalizers);
                eqFrequency |= hasEqFrequency(bank.synth.equalizers);
            }
            for (GestureEngine.Take take : bank.takes) {
                timedKeys |= take != null && take.keys != null;
                percLinks |= take != null && take.drawEnd > 0;
                longPercLinks |= take != null && take.duration > GestureEngine.MAX_CAPTURE_MS;
            }
        }
        int version;
        if (mediumLinked) version = MEDIUM_LINK_VERSION;
        else if (physical) version = PHYSICAL_VERSION;
        else if (samplePlayback) version = SAMPLE_PLAYBACK_VERSION;
        else if (weightedBrush) version = WEIGHTED_BRUSH_VERSION;
        else if (scene.phrase.setting() != 0) version = PHRASE_VERSION;
        else if (extended) version = ENGINE_CLIP_VERSION;
        else if (slicerClip) version = SAMPLE_CONTOUR_VERSION;
        else if (bankMute) version = BANK_MUTE_VERSION;
        else if (attackCurves) version = ATTACK_CURVE_VERSION;
        else if (synthEffects) version = SYNTH_EFFECT_VERSION;
        else if (modulation) version = MODULATION_VERSION;
        else if (eqFrequency) version = EQ_FREQUENCY_VERSION;
        else if (mixerEq) version = MIXER_EQ_VERSION;
        else if (synthBanks || timedKeys) version = FULL_FIELD_VERSION;
        else if (noteBanks) version = NOTE_BANK_VERSION;
        else if (percussion) version = FULL_DRUM_VERSION;
        else version = banks.length == 1 ? SINGLE_BANK_VERSION : MULTI_BANK_VERSION;

        if (scene.effects.grouped(RoutPercussionMix.Bus.DUCK) || scene.effects.grouped(RoutPercussionMix.Bus.DRUM))
            version = FX_SCOPE_VERSION;
        else if (synthDuck) version = SYNTH_DUCK_VERSION;
        else if (scene.groups.muteMask != 0) version = GROUP_MUTE_VERSION;
        else if (!scene.groups.same(RoutBankGroups.DIRECT)) version = BANK_GROUP_VERSION;
        if (leadVoices) version = LEAD_VERSION;
        if (longPercLinks) version = LONG_PERC_LINK_VERSION;
        else if (percLinks) version = PERC_LINK_VERSION;
        if (strikeSamples) version = SAMPLE_PROCESS_VERSION;
        if (cellSamples) version = SAMPLE_CELL_VERSION;
        for (Scene bank : banks) {
            if (bank.synth != null && bank.synth.sampleKit != null || bank.clips.hasSynthSample()) version = SYNTH_SAMPLE_VERSION;
        }
        for (Scene bank : banks) {
            RoutSampler synthSampler = bank.synth == null || bank.synth.sampleKit == null ? null : bank.synth.sampleKit.sampler;
            RoutSampler nodeSampler = bank.percussion == null ? null : bank.percussion.sampler;
            if (synthSampler != null && synthSampler.hasFormantTrace() || nodeSampler != null && nodeSampler.hasFormantTrace()
                    || bank.clips.hasSynthSampleFrom(RoutSampler.Control.FORM_GLIDE)) {
                version = TRACE_VERSION;
                break;
            }
            if (synthSampler != null && synthSampler.hasFormant() || nodeSampler != null && nodeSampler.hasFormant()
                    || bank.clips.hasSynthSampleFrom(RoutSampler.Control.FORM_SHIFT)) version = FORMANT_VERSION;
        }
        for (Scene bank : banks) {
            if (usesInsertsFrom(bank, RoutInsert.Type.COMB)) {
                version = FILTER_INSERT_VERSION;
                break;
            }
            if (usesInsertsFrom(bank, RoutInsert.Type.ROTARY)) version = INSERT_VERSION;
        }
        out.writeInt(version);
        if (version >= LEGACY_PERCUSSION) {
            out.writeByte(banks.length);
            out.writeByte(scene.activeBank);
            out.writeShort(scene.bpm);
            out.writeByte(scene.master);
            scene.effects.write(out, version >= FX_SCOPE_VERSION);
        } else if (version == MULTI_BANK_VERSION) {
            out.writeByte(scene.activeBank);
        }
        for (Scene bank : banks) writeBank(out, bank, version, portable);
        if (version >= PHRASE_VERSION) out.writeShort(scene.phrase.setting());
        if (version >= BANK_GROUP_VERSION) scene.groups.write(out, version >= GROUP_MUTE_VERSION);
    }

    private static boolean hasAttackCurves(RoutDrumPatch[] patches) {
        for (RoutDrumPatch patch : patches) if (patch != null && patch.hasAttackCurves()) return true;
        return false;
    }

    private static boolean usesInsertsFrom(Scene bank, RoutInsert.Type first) {
        return bank.clips.hasInsertsFrom(first) || bank.percussion != null && RoutInsert.usedFrom(bank.percussion.inserts, first)
                || bank.synth != null && RoutInsert.usedFrom(bank.synth.inserts, first);
    }

    private static void writeBank(DataOutputStream out, Scene scene, int version, RoutSliceSample.Portable portable)
            throws IOException {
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
            if (version >= LEGACY_PERCUSSION) out.writeShort(take.recordedBpm);
            if (version >= TIMED_KEYS_VERSION) writeKeys(out, take);
            if (version >= PERC_LINK_VERSION) {
                writeTakeTime(out, take.drawStart, take.duration);
                writeTakeTime(out, take.drawEnd, take.duration);
            }
        }
        for (GestureGroupMotion.State motion : scene.groupMotions) writeGroupMotion(out, motion);
        for (GestureEngine.GroupBlend blend : scene.groupBlends) {
            out.writeByte(blend == null ? GestureEngine.NO_LANE : blend.from);
            out.writeByte(blend == null ? GestureEngine.NO_LANE : blend.to);
            out.writeFloat(blend == null ? 0 : blend.amount);
        }
        boolean noteBanks = version >= NOTE_BANK_VERSION;
        boolean attackCurves = version >= ATTACK_CURVE_VERSION;
        boolean extended = version >= ENGINE_CLIP_VERSION;
        boolean physical = version >= PHYSICAL_VERSION;
        if (version >= LEGACY_PERCUSSION) writePercussion(out, scene.percussion, version);
        if (noteBanks) writeSynth(out, scene.synth, attackCurves, extended, physical, version);
        if (version >= MIXER_EQ_VERSION) {
            boolean eqFrequency = version >= EQ_FREQUENCY_VERSION;
            if (scene.percussion != null) writeEq(out, scene.percussion.equalizers, eqFrequency);
            if (scene.synth != null) writeEq(out, scene.synth.equalizers, eqFrequency);
        }
        if (version >= MODULATION_VERSION) scene.modulation.write(out);
        if (version >= SYNTH_EFFECT_VERSION && scene.synth != null) {
            scene.synth.effects.write(out);
            for (int send : scene.synth.ensembleSends) out.writeByte(send);
            if (version >= SYNTH_DUCK_VERSION) for (int key : scene.synth.duckKeys) out.writeByte(key);
        }
        if (version >= BANK_MUTE_VERSION) out.writeBoolean(scene.muted);
        if (version >= SLICER_CLIP_VERSION) {
            if (scene.percussion != null) scene.percussion.sampler.write(out, portable,
                    version >= WEIGHTED_BRUSH_VERSION, version >= SAMPLE_PLAYBACK_VERSION, version >= STRIKE_SAMPLE_VERSION, version >= SAMPLE_PROCESS_VERSION);
            if (version >= SAMPLE_CELL_VERSION && scene.percussion != null) scene.percussion.sampler.writeCellLayout(out);
            if (version >= FORMANT_VERSION && scene.percussion != null) scene.percussion.sampler.writeFormantSettings(out, version >= TRACE_VERSION);
            if (version >= SYNTH_SAMPLE_VERSION && scene.synth != null) {
                out.writeBoolean(scene.synth.sampleKit != null);
                if (scene.synth.sampleKit != null) {
                    out.writeByte(scene.synth.samplePaths);
                    RoutSampler voices = scene.synth.sampleKit.sampler;
                    voices.write(out, portable, true, true, true, true);
                    voices.writeCellLayout(out);
                    if (version >= FORMANT_VERSION) voices.writeFormantSettings(out, version >= TRACE_VERSION);
                }
            }
            if (version >= INSERT_VERSION) {
                if (scene.percussion != null) RoutInsert.write(out, scene.percussion.inserts);
                if (scene.synth != null) RoutInsert.write(out, scene.synth.inserts);
            }
            scene.clips.write(out, extended);
        }
    }

    static Scene read(DataInputStream in) throws IOException { return read(in, null); }

    static Scene read(DataInputStream in, RoutSliceSample.Store store) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Unsupported scene format");
        int version = in.readInt();
        if (version < 1 || version > FILTER_INSERT_VERSION) {
            throw new IOException("Unsupported scene format");
        }
        Scene result;
        if (version >= MULTI_BANK_VERSION) {
            int count = version >= LEGACY_PERCUSSION ? in.readUnsignedByte() : GestureEngine.MIDI_BANKS;
            if (count != 1 && count != GestureEngine.MIDI_BANKS) throw new IOException("Invalid scene bank count");
            int activeBank = bounded(in.readUnsignedByte(), 0, count - 1);
            int bpm = version >= PERCUSSION_VERSION ? readBpm(in) : RoutPercussion.DEFAULT_BPM;
            int master = version >= PERCUSSION_VERSION ? bounded(in.readUnsignedByte(), 0, 100) : 100;
            RoutPercussionMix.Settings effects = version >= EFFECTS_VERSION
                    ? RoutPercussionMix.Settings.read(in, version < MIXER_VERSION, version >= FX_SCOPE_VERSION) : RoutPercussionMix.Settings.DEFAULT;
            Scene[] banks = new Scene[count];
            int[] oldTempos = new int[count];
            int bankVersion = version >= LEGACY_PERCUSSION ? version : SINGLE_BANK_VERSION;
            for (int i = 0; i < count; i++) banks[i] = readBank(in, bankVersion, oldTempos, i, store);
            if (version == LEGACY_PERCUSSION) {
                bpm = oldTempos[activeBank];
                if (bpm == 0) for (int tempo : oldTempos) if (tempo > 0) { bpm = tempo; break; }
                if (bpm == 0) bpm = RoutPercussion.DEFAULT_BPM;
            }
            result = Scene.withBanks(banks, activeBank, bpm, master, effects);
        } else {
            result = readBank(in, version, null, 0, store);
        }
        if (version >= PHRASE_VERSION) {
            int setting = in.readShort();
            try {
                result = result.withPhrase(RoutSceneChain.Phrase.fromSetting(setting));
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid scene phrase", invalid);
            }
        }
        if (version >= BANK_GROUP_VERSION) result = result.withGroups(RoutBankGroups.read(in, version >= GROUP_MUTE_VERSION));
        if (in.read() != -1) throw new IOException("Unexpected scene data");
        return result;
    }

    private static Scene readBank(DataInputStream in, int version, int[] oldTempos, int bank,
                                  RoutSliceSample.Store store) throws IOException {
        int zRange = bounded(in.readInt(), 8, 120);
        GestureEngine.Take[] takes = new GestureEngine.Take[GestureEngine.LANES];
        for (int i = 0; i < takes.length; i++) {
            if (!in.readBoolean()) continue;
            int duration = bounded(in.readInt(), 80, version >= LONG_PERC_LINK_VERSION
                    ? RoutPercLink.MAX_CAPTURE_MS : GestureEngine.MAX_CAPTURE_MS);
            float speed = bounded(in.readFloat(), .25f, 4f);
            GestureEngine.Direction[] directions = GestureEngine.Direction.values();
            GestureEngine.Direction direction = directions[bounded(in.readUnsignedByte(),
                    0, directions.length - 1)];
            boolean retrigger = in.readBoolean();
            boolean playing = in.readBoolean();
            GestureEngine.Placement pose = readPlacement(in, version);
            int count = bounded(in.readInt(), 1, duration > GestureEngine.MAX_CAPTURE_MS
                    ? RoutPercLink.DRAW_POINT_BUDGET + 3 : MAX_SAMPLES);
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
            int bpm = version >= LEGACY_PERCUSSION ? readBpm(in) : RoutPercussion.DEFAULT_BPM;
            ArrayList<RoutSynth.Key> keys = version >= TIMED_KEYS_VERSION ? readKeys(in, duration) : null;
            int drawStart = version >= PERC_LINK_VERSION ? bounded(readTakeTime(in, duration), 0, duration - 1) : 0;
            int drawEnd = version >= PERC_LINK_VERSION ? bounded(readTakeTime(in, duration), 0, duration) : 0;
            if ((drawStart != 0 || drawEnd != 0) && (keys != null || drawEnd <= drawStart))
                throw new IOException("Invalid drawn gate");
            takes[i] = new GestureEngine.Take(path, duration, speed, direction,
                    retrigger, pose, playing, controls, translation, groupPose, group, bpm, keys, drawStart, drawEnd);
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
        RoutPercussion percussion = version >= LEGACY_PERCUSSION ? readPercussion(in, version, oldTempos, bank) : null;
        RoutSynth synth = version >= NOTE_BANK_VERSION ? readSynth(in, version) : null;
        if (synth != null && synth.enabled && percussion != null && percussion.enabled) {
            throw new IOException("Conflicting bank instruments");
        }
        if (version >= MIXER_EQ_VERSION) {
            boolean eqFrequency = version >= EQ_FREQUENCY_VERSION;
            if (percussion != null) {
                readEq(in, percussion.equalizers, eqFrequency);
                percussion.updateMix();
            }
            if (synth != null) {
                readEq(in, synth.equalizers, eqFrequency);
                synth.updateMix();
            }
        }
        RoutModulation.Config modulation = version >= MODULATION_VERSION
                ? RoutModulation.Config.read(in) : RoutModulation.Config.DEFAULT;
        if (version >= SYNTH_EFFECT_VERSION && synth != null) {
            synth.effects = RoutSynthBankFx.Settings.read(in);
            for (int i = 0; i < synth.ensembleSends.length; i++) {
                synth.ensembleSends[i] = bounded(in.readUnsignedByte(), 0, 100);
            }
            if (version >= SYNTH_DUCK_VERSION) {
                for (int i = 0; i < synth.duckKeys.length; i++) synth.duckKeys[i] = bounded(in.readUnsignedByte(), 0, 100);
            }
            synth.updateMix();
        }
        boolean muted = version >= BANK_MUTE_VERSION && in.readBoolean();
        if (version >= SLICER_CLIP_VERSION && percussion != null) {
            percussion.sampler.read(in, store, version >= SLICE_EDIT_VERSION, version >= SAMPLE_ENGINE_VERSION,
                    version >= SAMPLE_CONTOUR_VERSION, version >= WEIGHTED_BRUSH_VERSION, version >= SAMPLE_PLAYBACK_VERSION, version >= STRIKE_SAMPLE_VERSION, version >= SAMPLE_PROCESS_VERSION);
        }
        if (version >= SAMPLE_CELL_VERSION && percussion != null) {
            percussion.sampler.readCellLayout(in);
            if (percussion.sampler.cells && synth == null) throw new IOException("Missing sample pitch field");
        }
        if (version >= FORMANT_VERSION && percussion != null) percussion.sampler.readFormantSettings(in, version >= TRACE_VERSION);
        if (version >= SYNTH_SAMPLE_VERSION && synth != null && in.readBoolean()) {
            synth.samplePaths = bounded(in.readUnsignedByte(), 0, (1 << GestureEngine.LANES) - 1);
            RoutSampler voices = synth.ensureSampleKit().sampler;
            voices.read(in, store, true, true, true, true, true, true, true);
            voices.readCellLayout(in);
            if (version >= FORMANT_VERSION) voices.readFormantSettings(in, version >= TRACE_VERSION);
            if (!voices.cells) throw new IOException("Missing synth sample assignments");
        }
        if (version >= INSERT_VERSION) {
            if (percussion != null) RoutInsert.read(in, percussion.inserts);
            if (synth != null) RoutInsert.read(in, synth.inserts);
        }
        RoutParameterClips clips = version >= SLICER_CLIP_VERSION
                ? RoutParameterClips.read(in, version >= ENGINE_CLIP_VERSION) : new RoutParameterClips();
        if (version == SAMPLE_CELL_VERSION && percussion != null && percussion.sampler.cells) {
            synth.ensureSampleKit().sampler.apply(percussion.sampler);
            if (percussion.enabled && percussion.sampler.enabled) {
                synth.samplePaths = (1 << GestureEngine.LANES) - 1;
                synth.enabled = true;
                synth.output = RoutMidiNotes.Output.INTERNAL;
                synth.muteMask = percussion.muteMask;
                synth.soloMask = percussion.soloMask;
                synth.bankLevel = percussion.bankLevel;
                for (int i = 0; i < GestureEngine.LANES; i++) {
                    synth.grids[i] = percussion.grids[i];
                    synth.links[i] = RoutPercLink.OFF;
                    synth.mix[i][0] = percussion.levels[i];
                    synth.mix[i][1] = percussion.pans[i];
                    synth.mix[i][2] = percussion.sends[i][RoutPercussionMix.DELAY];
                    synth.mix[i][3] = percussion.sends[i][RoutPercussionMix.REVERB];
                    synth.duckKeys[i] = percussion.sends[i][RoutPercussionMix.DUCK];
                    synth.ensembleSends[i] = 0;
                    synth.equalizers[i] = percussion.equalizers[i];
                }
                synth.effects = RoutSynthBankFx.Settings.DEFAULT;
                synth.updateMix();
                clips.migrateCellAutomation();
                percussion.enabled = false;
            }
            percussion.sampler.setCells(false);
        }
        return new Scene(takes, zRange, groupMotions, groupBlends, percussion, synth, modulation, muted, clips);
    }

    private static boolean hasEq(RoutMixerEq.Settings[] equalizers) {
        for (RoutMixerEq.Settings eq : equalizers) if (eq != RoutMixerEq.Settings.FLAT) return true;
        return false;
    }

    private static boolean hasEqFrequency(RoutMixerEq.Settings[] equalizers) {
        for (RoutMixerEq.Settings eq : equalizers) if (eq.midStep != 0) return true;
        return false;
    }

    private static void writeEq(DataOutputStream out, RoutMixerEq.Settings[] equalizers, boolean frequency)
            throws IOException {
        for (RoutMixerEq.Settings eq : equalizers) {
            for (RoutMixerEq.Band band : RoutMixerEq.BANDS) out.writeByte(eq.gain(band));
            if (frequency) out.writeByte(eq.midStep);
        }
    }

    private static void readEq(DataInputStream in, RoutMixerEq.Settings[] equalizers, boolean frequency)
            throws IOException {
        int max = RoutMixerEq.MAX_GAIN;
        for (int channel = 0; channel < equalizers.length; channel++) {
            int low = bounded(in.readByte(), -max, max);
            int mid = bounded(in.readByte(), -max, max);
            int high = bounded(in.readByte(), -max, max);
            int step = frequency ? bounded(in.readByte(), RoutMixerEq.MIN_MID_STEP, RoutMixerEq.MAX_MID_STEP) : 0;
            equalizers[channel] = RoutMixerEq.Settings.of(low, mid, high, step);
        }
    }

    private static int readBpm(DataInputStream in) throws IOException {
        return bounded(in.readUnsignedShort(), RoutPercussion.MIN_BPM, RoutPercussion.MAX_BPM);
    }

    private static void writePercussion(DataOutputStream out, RoutPercussion kit, int version) throws IOException {
        out.writeBoolean(kit != null);
        if (kit == null) return;
        out.writeBoolean(kit.enabled);
        out.writeByte(kit.bankLevel);
        out.writeByte(kit.muteMask);
        out.writeByte(kit.soloMask);
        for (int grid : kit.grids) out.writeByte(grid);
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            out.writeFloat(kit.x[i]);
            out.writeFloat(kit.y[i]);
            out.writeByte(kit.levels[i]);
            out.writeByte(kit.pans[i]);
            kit.patches[i].write(out, version >= ATTACK_CURVE_VERSION, version >= ENGINE_CLIP_VERSION,
                    version >= PHYSICAL_VERSION);
            for (int send : kit.sends[i]) out.writeByte(send);
        }
        if (version >= NOTE_BANK_VERSION) {
            out.writeByte(kit.output.ordinal());
            for (int note : kit.midiNotes) out.writeByte(note);
        }
        if (version >= MEDIUM_LINK_VERSION) out.writeBoolean(kit.mediumLinked);
    }

    private static RoutPercussion readPercussion(DataInputStream in, int version, int[] oldTempos, int bank)
            throws IOException {
        if (!in.readBoolean()) return null;
        RoutPercussion kit = new RoutPercussion();
        kit.enabled = in.readBoolean();
        boolean legacy = version == LEGACY_PERCUSSION;
        if (legacy) {
            oldTempos[bank] = readBpm(in);
            java.util.Arrays.fill(kit.grids, readGrid(in));
        } else {
            kit.bankLevel = bounded(in.readUnsignedByte(), 0, 100);
            kit.muteMask = bounded(in.readUnsignedByte(), 0, (1 << RoutPercussion.PADS) - 1);
            kit.soloMask = bounded(in.readUnsignedByte(), 0, (1 << RoutPercussion.PADS) - 1);
            for (int i = 0; i < kit.grids.length; i++) kit.grids[i] = readGrid(in);
        }
        for (int i = 0; i < RoutPercussion.PADS; i++) {
            kit.x[i] = bounded(in.readFloat(), 0, 1);
            kit.y[i] = bounded(in.readFloat(), 0, 1);
            if (!legacy) {
                kit.levels[i] = bounded(in.readUnsignedByte(), 0, 100);
                kit.pans[i] = bounded(in.readByte(), -100, 100);
            }
            if (legacy) {
                int sound = bounded(in.readUnsignedByte(), 0, RoutPercussion.SOUNDS.length - 1);
                kit.patches[i] = RoutDrumPatch.preset(sound);
            } else {
                kit.patches[i] = RoutDrumPatch.read(in, version >= ADSR_VERSION, version >= FULL_DRUM_VERSION,
                        false, version >= ATTACK_CURVE_VERSION, version >= ENGINE_CLIP_VERSION, version >= PHYSICAL_VERSION);
                if (version >= EFFECTS_VERSION) {
                    for (int send = 0; send < kit.sends[i].length; send++) {
                        kit.sends[i][send] = bounded(in.readUnsignedByte(), 0, 100);
                    }
                }
                if (version < MIXER_VERSION) readControls(in, version);
            }
        }
        if (version >= NOTE_BANK_VERSION) {
            kit.output = readNoteOutput(in);
            for (int i = 0; i < kit.midiNotes.length; i++) {
                kit.midiNotes[i] = bounded(in.readByte(), RoutPercussion.AUTO_GM, 127);
            }
        }
        if (version >= MEDIUM_LINK_VERSION) kit.mediumLinked = in.readBoolean();
        kit.updateMix();
        return kit;
    }

    // Short takes retain the existing unsigned 16-bit time fields in every scene version.
    private static void writeTakeTime(DataOutputStream out, int time, int duration) throws IOException {
        if (duration <= 0xffff) out.writeShort(time);
        else out.writeInt(time);
    }

    private static int readTakeTime(DataInputStream in, int duration) throws IOException {
        return duration <= 0xffff ? in.readUnsignedShort() : in.readInt();
    }

    private static void writeKeys(DataOutputStream out, GestureEngine.Take take) throws IOException {
        out.writeShort(take.keys == null ? 0 : take.keys.size());
        if (take.keys == null) return;
        for (RoutSynth.Key key : take.keys) {
            writeTakeTime(out, key.strike.time, take.duration);
            writeTakeTime(out, key.end, take.duration);
            out.writeByte(key.note);
            out.writeByte(key.velocity);
            out.writeFloat(key.strike.x);
            out.writeFloat(key.strike.y);
            out.writeFloat(key.strike.z);
        }
    }

    private static ArrayList<RoutSynth.Key> readKeys(DataInputStream in, int duration) throws IOException {
        int count = bounded(in.readUnsignedShort(), 0, RoutSynth.MAX_KEY_NOTES);
        if (count == 0) return null;
        ArrayList<RoutSynth.Key> keys = new ArrayList<>(count);
        int end = 0;
        for (int i = 0; i < count; i++) {
            int start = bounded(readTakeTime(in, duration), end, duration - 1);
            end = bounded(readTakeTime(in, duration), start + 1, duration);
            int pitch = bounded(in.readUnsignedByte(), 0, 127);
            int velocity = bounded(in.readUnsignedByte(), 1, 127);
            GestureEngine.Sample strike = new GestureEngine.Sample(start, bounded(in.readFloat(), 0, 1),
                    bounded(in.readFloat(), 0, 1), bounded(in.readFloat(), 0, 1), 0, 0);
            keys.add(new RoutSynth.Key(strike, end, pitch, velocity));
        }
        return keys;
    }

    private static void writeSynth(DataOutputStream out, RoutSynth synth, boolean attackCurves,
                                   boolean extended, boolean physical, int version) throws IOException {
        out.writeBoolean(synth != null);
        if (synth == null) return;
        out.writeBoolean(synth.enabled);
        out.writeByte(synth.output.ordinal());
        out.writeByte(synth.root);
        out.writeByte(synth.scale);
        out.writeByte(synth.octave);
        for (int grid : synth.grids) out.writeByte(grid);
        out.writeByte(synth.octaves);
        for (int cell = 0; cell < RoutSynth.CELLS; cell++) {
            out.writeFloat(synth.cellX[cell]);
            out.writeFloat(synth.cellY[cell]);
            out.writeByte(synth.cellSize[cell]);
        }
        for (int[] strip : synth.mix) {
            for (int level : strip) out.writeByte(level);
        }
        out.writeByte(synth.muteMask);
        out.writeByte(synth.soloMask);
        for (int path = 0; path < synth.patches.length; path++) {
            RoutDrumPatch patch = synth.patches[path];
            out.writeBoolean(patch != null);
            if (patch == null) continue;
            out.writeUTF(synth.soundNames[path] == null ? patch.engine.label : synth.soundNames[path]);
            patch.write(out, attackCurves, extended, physical);
        }
        out.writeByte(synth.bankLevel);
        out.writeBoolean(synth.keyboard);
        for (int cell = RoutSynth.CELLS; cell < RoutSynth.FIELD_CELLS; cell++) {
            out.writeFloat(synth.cellX[cell]);
            out.writeFloat(synth.cellY[cell]);
            out.writeByte(synth.cellSize[cell]);
        }
        if (version >= PERC_LINK_VERSION) {
            for (RoutPercLink link : synth.links) {
                out.writeByte(link.source);
                if (link.source >= 0) {
                    out.writeByte(link.cycles);
                    out.writeByte(link.node);
                    out.writeByte(link.pull);
                }
            }
        }
    }

    private static RoutSynth readSynth(DataInputStream in, int version) throws IOException {
        if (!in.readBoolean()) return null;
        RoutSynth synth = new RoutSynth();
        synth.enabled = in.readBoolean();
        synth.output = readNoteOutput(in);
        synth.root = bounded(in.readUnsignedByte(), 0, RoutSynth.ROOTS.length - 1);
        synth.scale = bounded(in.readUnsignedByte(), 0, RoutSynth.SCALES.length - 1);
        synth.octave = bounded(in.readUnsignedByte(), 0, 8 - RoutSynth.MIN_OCTAVES);
        if (version >= SYNTH_TIMING_VERSION) {
            for (int i = 0; i < synth.grids.length; i++) synth.grids[i] = readGrid(in);
        }
        synth.octaves = version >= SYNTH_CELLS_VERSION
                ? bounded(in.readUnsignedByte(), RoutSynth.MIN_OCTAVES, RoutSynth.MAX_OCTAVES)
                : RoutSynth.MIN_OCTAVES;
        synth.octave = bounded(synth.octave, 0, synth.maxOctave());
        if (version >= SYNTH_CELLS_VERSION) {
            for (int cell = 0; cell < RoutSynth.CELLS; cell++) {
                synth.cellX[cell] = bounded(in.readFloat(), RoutSynth.DEFAULT_SITE, 1);
                synth.cellY[cell] = bounded(in.readFloat(), RoutSynth.DEFAULT_SITE, 1);
                synth.cellSize[cell] = bounded(in.readByte(), -100, 100);
            }
            for (int path = 0; path < synth.mix.length; path++) {
                for (RoutSynth.Mix parameter : RoutSynth.MIX) {
                    int min = parameter == RoutSynth.Mix.PAN ? -100 : 0;
                    synth.setMix(path, parameter, bounded(in.readByte(), min, 100));
                }
            }
        }
        if (version >= SYNTH_PATCH_VERSION) {
            int mask = (1 << GestureEngine.LANES) - 1;
            synth.muteMask = bounded(in.readUnsignedByte(), 0, mask);
            synth.soloMask = bounded(in.readUnsignedByte(), 0, mask);
            for (int path = 0; path < synth.patches.length; path++) {
                if (!in.readBoolean()) continue;
                String name = in.readUTF();
                RoutDrumPatch patch = RoutDrumPatch.read(in, true, true, true, version >= ATTACK_CURVE_VERSION,
                        version >= ENGINE_CLIP_VERSION, version >= PHYSICAL_VERSION);
                if (name.trim().isEmpty() || name.length() > RoutDrumPresets.MAX_NAME
                        || patch.engine.pages == null || patch.sound >= RoutSynthPresets.CATEGORIES.length
                        || version < LEAD_VERSION && patch.needsLeadFormat()) {
                    throw new IOException("Invalid SYNTH patch");
                }
                synth.patches[path] = patch;
                synth.soundNames[path] = name;
            }
        }
        if (version >= SYNTH_KEYS_VERSION) {
            synth.bankLevel = bounded(in.readUnsignedByte(), 0, 100);
            synth.keyboard = in.readBoolean();
        }
        if (version >= FULL_FIELD_VERSION) {
            for (int cell = RoutSynth.CELLS; cell < RoutSynth.FIELD_CELLS; cell++) {
                synth.cellX[cell] = bounded(in.readFloat(), RoutSynth.DEFAULT_SITE, 1);
                synth.cellY[cell] = bounded(in.readFloat(), RoutSynth.DEFAULT_SITE, 1);
                synth.cellSize[cell] = bounded(in.readByte(), -100, 100);
            }
        } else {
            // Older pitch sites were relative to one of two inset rectangles.
            int leftOctaves = (synth.octaves + 1) / 2;
            for (int cell = 0; cell < RoutSynth.CELLS; cell++) {
                if (synth.cellX[cell] < 0 || synth.cellY[cell] < 0) continue;
                synth.cellX[cell] = (cell / 12 < leftOctaves ? .08f : .55f) + .37f * synth.cellX[cell];
                synth.cellY[cell] = .085f + .83f * synth.cellY[cell];
            }
        }
        if (version >= PERC_LINK_VERSION) {
            for (int p = 0; p < synth.links.length; p++) {
                int source = bounded(in.readByte(), -1, GestureEngine.MIDI_BANKS * GestureEngine.LANES - 1);
                if (source < 0) continue;
                int cycles = bounded(in.readUnsignedByte(), 1, RoutPercLink.MAX_CYCLES);
                if (version < LONG_PERC_LINK_VERSION && !RoutPercLink.legacyCycles(cycles))
                    throw new IOException("Invalid PERC LINK cycles");
                synth.links[p] = new RoutPercLink(source, cycles, bounded(in.readByte(), -1, GestureEngine.LANES - 1),
                        bounded(in.readUnsignedByte(), 0, 100));
            }
        }
        synth.updateMix();
        return synth;
    }

    private static RoutMidiNotes.Output readNoteOutput(DataInputStream in) throws IOException {
        RoutMidiNotes.Output[] values = RoutMidiNotes.Output.values();
        return values[bounded(in.readUnsignedByte(), 0, values.length - 1)];
    }

    private static int readGrid(DataInputStream in) throws IOException {
        return bounded(in.readUnsignedByte(), 0, RoutPercussion.GRIDS.length - 1);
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
