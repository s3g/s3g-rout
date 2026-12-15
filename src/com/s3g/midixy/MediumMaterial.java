package com.s3g.midixy;

// The 16 public substrates from s3g-dsp's Ambi Encoder Modal, using its first four modal pairs.
// Copyright (c) 2026, Shawn Greenlee. BSD 3-Clause, see LICENSE.
enum MediumMaterial {
    DEEP_BRONZE("Deep Bronze", 11.50f, 0.34f, 720.0f, 0.50f,
            new float[]{1.0000f, 1.0375f, 1.6630f, 2.0000f, 2.6970f, 3.0000f, 5.0000f, 5.1200f},
            new float[]{1.35f, 1.00f, 0.82f, 0.58f}, new float[]{0.82f, 1.00f, 0.58f, 0.42f}),
    TIERED_BRONZE("Tiered Bronze", 8.50f, 0.20f, 720.0f, 0.50f,
            new float[]{1.00f, 1.006f, 2.00f, 2.014f, 2.40f, 2.414f, 3.00f, 3.025f},
            new float[]{1.35f, 1.00f, 0.82f, 0.58f}, new float[]{0.82f, 1.00f, 0.58f, 0.42f}),
    BROAD_BRONZE("Broad Bronze", 10.80f, 0.30f, 720.0f, 0.50f,
            new float[]{1.0000f, 1.0200f, 2.0000f, 2.1053f, 2.9649f, 3.0000f, 3.5789f, 3.6491f},
            new float[]{1.35f, 1.00f, 0.82f, 0.58f}, new float[]{0.82f, 1.00f, 0.58f, 0.42f}),
    BRIGHT_BRONZE("Bright Bronze", 4.20f, 0.38f, 720.0f, 0.50f,
            new float[]{1.00f, 1.08f, 2.00f, 2.08f, 4.00f, 4.12f, 5.10f, 5.35f},
            new float[]{1.35f, 1.00f, 0.82f, 0.58f}, new float[]{0.16f, 0.32f, 0.68f, 0.78f}),
    CARBON("Carbon Laminate", 5.80f, 0.62f, 1500.0f, 0.68f,
            new float[]{1.0000f, 1.0060f, 2.7423f, 2.7670f, 4.0000f, 4.0320f, 5.8420f, 5.9472f},
            new float[]{1.05f, 0.82f, 0.96f, 0.72f}, new float[]{0.92f, 1.00f, 0.78f, 0.90f}),
    GLASS("Glass Plate", 9.20f, 0.48f, 1100.0f, 0.55f,
            new float[]{1.0000f, 1.0030f, 2.0428f, 2.0510f, 2.9572f, 2.9749f, 3.7808f, 3.7997f},
            new float[]{1.15f, 0.96f, 0.82f, 0.91f}, new float[]{0.42f, 0.65f, 0.88f, 1.00f}),
    STEEL("Steel Shell", 13.0f, 0.40f, 360.0f, 0.40f,
            new float[]{1.0000f, 1.0015f, 1.6150f, 1.6182f, 2.3200f, 2.3258f, 3.1150f, 3.1243f},
            new float[]{1.30f, 1.10f, 0.92f, 0.78f}, new float[]{1.00f, 0.92f, 0.82f, 0.88f}),
    ALUMINUM("Aluminum Plate", 7.00f, 0.52f, 760.0f, 0.52f,
            new float[]{1.0000f, 1.0040f, 1.9062f, 1.9176f, 3.0938f, 3.1093f, 3.4166f, 3.4439f},
            new float[]{1.18f, 0.94f, 0.82f, 0.72f}, new float[]{0.72f, 0.88f, 1.00f, 0.90f}),
    PORCELAIN("Porcelain Shell", 6.20f, 0.58f, 620.0f, 0.50f,
            new float[]{1.0000f, 1.0060f, 1.7350f, 1.7558f, 2.5800f, 2.6032f, 3.5350f, 3.5986f},
            new float[]{1.20f, 0.82f, 1.00f, 0.68f}, new float[]{1.00f, 0.62f, 0.90f, 0.52f}),
    EARTHENWARE("Earthenware", 3.10f, 0.78f, 900.0f, 0.65f,
            new float[]{1.0000f, 1.0180f, 1.5000f, 1.5375f, 2.0800f, 2.1216f, 2.7400f, 2.8359f},
            new float[]{1.05f, 0.78f, 0.62f, 0.50f}, new float[]{1.00f, 0.84f, 0.66f, 0.50f}),
    SPRUCE("Spruce Plate", 4.30f, 0.72f, 480.0f, 0.44f,
            new float[]{1.0000f, 1.0080f, 2.7614f, 2.8001f, 4.0000f, 4.0480f, 5.9390f, 6.0934f},
            new float[]{1.10f, 0.72f, 0.98f, 0.60f}, new float[]{1.00f, 0.96f, 0.84f, 0.72f}),
    TENSIONED_SKIN("Tensioned Skin", 4.80f, 0.62f, 230.0f, 0.82f,
            new float[]{1.0000f, 1.0040f, 1.5933f, 1.6045f, 2.1355f, 2.1548f, 2.2954f, 2.3046f},
            new float[]{1.10f, 1.00f, 0.92f, 0.86f}, new float[]{1.00f, 0.92f, 0.84f, 0.72f}),
    LOADED_MEMBRANE("Loaded Membrane", 3.90f, 0.82f, 180.0f, 0.74f,
            new float[]{1.0000f, 1.0100f, 2.1073f, 2.1368f, 2.7397f, 2.7890f, 3.2378f, 3.2701f},
            new float[]{1.25f, 0.82f, 0.74f, 1.05f}, new float[]{1.00f, 0.68f, 0.52f, 0.80f}),
    COUPLED_MEMBRANE("Coupled Membrane", 5.60f, 0.58f, 210.0f, 0.78f,
            new float[]{1.0000f, 1.0280f, 1.5933f, 1.6491f, 2.1355f, 2.2252f, 2.2954f, 2.3643f},
            new float[]{1.15f, 1.05f, 0.98f, 0.90f}, new float[]{1.00f, 0.96f, 0.88f, 0.80f}),
    CAVITY_MEMBRANE("Cavity Membrane", 6.40f, 0.66f, 95.0f, 0.48f,
            new float[]{1.0000f, 1.0250f, 1.3400f, 1.3561f, 2.1351f, 2.1692f, 2.8616f, 2.9131f},
            new float[]{1.45f, 1.15f, 0.90f, 0.76f}, new float[]{1.00f, 0.82f, 0.70f, 0.60f}),
    LOOSE_MEMBRANE("Loose Membrane", 2.70f, 0.96f, 260.0f, 0.92f,
            new float[]{1.0000f, 1.0180f, 1.6230f, 1.6619f, 2.2263f, 2.2976f, 2.4120f, 2.4602f},
            new float[]{1.00f, 0.80f, 0.66f, 0.72f}, new float[]{1.00f, 0.82f, 0.64f, 0.72f});

    static final MediumMaterial[] VALUES = values();
    static final String[] NAMES = new String[VALUES.length];
    static {
        for (MediumMaterial material : VALUES) NAMES[material.ordinal()] = material.label;
    }

    final String label;
    final float decay, falloff, corner, radiation;
    final float[] ratios, decayWeight, spectralWeight;

    MediumMaterial(String label, float decay, float falloff, float corner, float radiation,
                   float[] ratios, float[] decayWeight, float[] spectralWeight) {
        this.label = label;
        this.decay = decay;
        this.falloff = falloff;
        this.corner = corner;
        this.radiation = radiation;
        this.ratios = ratios;
        this.decayWeight = decayWeight;
        this.spectralWeight = spectralWeight;
    }
}
