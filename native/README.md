# Native PERC and SYNTH engines

The FULL engine adapters, parameter pages, and preset recipes come from
s3g TRKR at revision `5a3e8d8`. The synthesis cores in `thru/` are the
s3g Thru headers distributed with TRKR from Thru revision `f57f032`.
[Thru license](thru/LICENSE)

In PERC, ROUT runs each FULL engine with a fixed patch per strike. The native
bridge renders stereo blocks into the same mixer and ADSR used by the
LITE engines. RESON's density detector follows overlapping voices on
each node. The factory presets use ROUT's drum categories and strike
pitch and pressure mapping.

Membrane Kick adapts the twelve modes, sixteen surface pickups and factory
recipes from s3g-dsp at revision `ed75ef2`. It renders the stereo pickup fold
and uses ROUT's per-strike voice allocation and mixer.
[Source](https://github.com/s3g/s3g-dsp/tree/ed75ef2646c574fe8f9f3f66628b0c4c290ff562/dsp) ·
[BSD 3-Clause License](../LICENSE)

SYNTH uses the same FM, TABLE, NOISE, and RESON cores, plus the LOWFORM
adapter and headers distributed with TRKR. Each path has a native voice.
The path's note gate runs separate amp and filter ADSRs. ROUT sums the
engine's two outputs before applying the path's pan and send settings.

SCANNED uses Thru's 64-point string model, spectrum projection and readout
from revision `e3588fb` through a single-string adapter. ROUT keeps one
model per active SYNTH path and sends the path's contact size to it.
[Thru license](thru/LICENSE)

SCANNED's STRING model adapts pitched feedback, filtered loss, and soft
saturation from s3g-mc's `render_karplus_field` at revision `e5be9b8`.
The [s3g-mc source and license](https://github.com/s3g/s3g-mc/tree/e5be9b8)
use Zero-Clause BSD.

ROUT's Java MEDIUM engine adapts the two-way fractional delays and junction
scattering from `s3g_fractional_waveguide_network.h`, and the modal ratios,
material weights, and distributed pickup shapes from
`s3g_accelerometer_field_encoder.h`, both at s3g-dsp revision `ed75ef2`.
It uses one six-junction network and eight modes per PERC bank.
