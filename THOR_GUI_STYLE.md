# s3g Thor GUI style guide

Use this guide when adding a screen to ROUT, SLAB, TRKR, FIZR or SIFT, or building another dual-screen instrument. ROUT is the reference for shared navigation, editors, sound browsing and dialogs. The Output card layout comes from TRKR. Start with the corresponding component and keep the instrument’s own lane count, engines and performance surface.

## Navigation

| Situation | Placement and behavior |
| --- | --- |
| Switch the primary performance surface | Keep the selector on the lower display. A tap switches the upper display directly and preserves the selected lane. Selecting the current tab keeps it open. TRKR’s Grid, Geometry, Warps and Meters use this pattern. |
| Return from a child editor | Put Back in the upper-right header slot. Return to the control or list that opened the editor. Keep a contextual action such as Control Clip beside Back. |
| Upper surface has a persistent lower selector | Omit the upper Back button and its touch target. Keep useful local controls in place, such as Draw / Parameters on Warps or Lanes / Mix on Meters. |
| Open a lower Setup detail | Back occupies the slot that opened the detail. Align Files and Record actions to the existing rows. Reserve space above the fixed footer when a page has extra actions. |
| Change scenes or banks | Highlight the active choice. Keep scene actions at the same height for empty and populated libraries. Keep transport, Undo, Redo and Clipboard in their established slots wherever those actions are available. |

## Type, color and input

Use **IBM Plex Mono Medium** for navigation and button labels, and **IBM Plex Mono Regular** for ordinary readouts. Navigation, browser commands and dialog actions use uppercase single-line labels, centered, with font padding disabled. Preserve mixed case for user names, descriptive text and units such as ms, Hz and dB. ROUT fits them from 14 sp down to 10 sp in 1 sp steps. Use the same width, height and font metrics for canvas labels. Acronyms and short labels should still read at the same weight as their neighbors.

| Role | Source color (sRGB) | Use |
| --- | --- | --- |
| Background / control face | `#131614` / `#1D231E` | Page and resting button or card |
| Divider / active face | `#3A453B` / `#2F3D2F` | Separators, outlines and selected controls |
| Text / secondary text | `#EAF0E5` / `#A4B1A5` | Values and labels |
| Accent / modulation | `#D8F1A6` / `#8EE6CE` | Selected tabs, focus and modulation |

A selected tab has an accent underline of 2 dp. The inactive rule is 1 dp. Keep D-pad focus visually distinct from selection. Use lane colors for lane identity, including TRKR’s A/B/X/Y envelope traces. Use solid function colors and centered icons for the chain transport. Source colors come from the Android palette; display capture color profiles can change the sampled RGB values. [ROUT palette, type and control states](src/com/s3g/midixy/PanelStyle.java)

Draw, hit-test and position the D-pad focus ring from the same bounds. Check the left/top edge, the last visible pixel and the gap between buttons. A double tap on a resettable parameter restores that parameter’s default. Keep a single tap or slider drag available for normal editing. If a control is disabled, skip it during D-pad navigation.

## Choosing a control style

Use the purpose of a tap to choose its appearance. METERS’ LANES / MIX selector is the reference for switching views. Keep both labels visible, keep their positions fixed and underline the current view. A title such as PARAMETERS can be a navigation tab even though the page it opens contains parameters.

| What the user does | Treatment | Examples |
| --- | --- | --- |
| Chooses a view or editing target | Use text tabs on one baseline. Give the selection the 2 dp accent underline and keep the inactive rule quiet. Keep the full tab area touchable. | LANES / MIX, DRAW / PARAMETERS, warp passes 1–4 |
| Changes a stored value | Use a thin, low-contrast outline around the field. Show the label and current value together. Use a rail for a continuous value or a small disclosure arrow for a choice. | Warp Cycle, Type, Mix |
| Runs a command once | Use a compact verb on a neutral button face with a brief pressed state. Keep its resting appearance quiet after the action completes. | Rotate Hits, Save Warp |
| Turns a function on or off | Show its state in words or with a check. A tinted face can reinforce the state. | Lane Bypass On / Off |
| Reads information | Use plain text aligned with the graph or meter. Reserve lane colors for lane identity. | Visit count, cell number, signal level |

Draw a persistent underline for the selected view and keep both view names in place. A tap on the current tab keeps it selected. Give keyboard and D-pad focus their own outline so moving focus leaves the selection legible. For a compact mixer switch use M ON / M OFF or S ON / S OFF, with an accent and tinted face while engaged. A command shows feedback during the press and returns to its neutral face on release or cancel. In the Sound Browser’s engine chooser, a check marks the current engine and a separate outline follows the D-pad candidate. In a scoped editor such as TRKR Cell Locks, show the selected target and its eligible controls. Put Back in its normal slot and omit destinations that would silently leave that edit. In a floating dialog, reserve accent text and a short underline for its primary action.

TRKR’s upper WARPS and METERS share header tab positions and touch geometry. DRAW / PARAMETERS uses the same baseline as LANES / MIX. On GEOMETRY, Rotate Hits is a momentary action. On WARPS, Lane Bypass and Audition Draft display their lasting state, while each editable warp field encloses its name, value and rail or choice arrow. Read-only values use plain text.

Keep solid function colors for performance controls such as Play, Stop and Record, paired with their icon or label. On a dense page, give editable fields quiet borders and group related fields with spacing. Let the graph carry the strongest contrast. D-pad focus should remain visible independently of which tab is selected.

## Shared components

| Component | Implementation details |
| --- | --- |
| Lower console | Use equal-weight columns, 42 dp action buttons and a 5 dp horizontal gap on ordinary action rows. Preserve the separate lane and footer spacing. Allocate leftover pixels in the same order as Android’s weighted layout. Use one set of rectangles for drawing and input. |
| Sound and engine editors | Place Amp ADSR, Filter ADSR and engine tabs in the same order. The common envelope fields read Attack, Attack Curve, Decay, Sustain and Release. Keep the amp fields on one row on the wide display. Put filter-specific controls below. The graph expands into the space above the fields. |
| Parameter and FX cards | Use four columns for engine and FX parameters. ROUT uses a 94 dp row including its 5 dp gutter, and a 68 dp row for envelope parameters. Keep the label, value and slider in the same order. Give text in bordered controls at least 8 dp horizontal inset (or the equivalent canvas inset). In compact rows reserve space for the value before fitting the label. Inset the text within its column so the slider rail and touch target stay aligned. Show engine-specific paging above the cards. |
| Sound browser | Keep the header, engine selector, preset list and bottom audition/load row aligned. Change the number of category tabs or footer actions to suit the instrument. |
| Mix, Sends and Bank Mix | Align strip tops, dividers and bottoms across the display. Keep mute/solo under the channel and the selected lane identifiable by both its label and focus state. Bank Mix uses eight strips with a level fader and mute for each audio bank. |
| Output | Use the three-column, two-row card grid with a label above each value. Keep its measured outer rectangles when a card has a different parameter or is unavailable. |
| Full-screen editors | Use the upper display when the performer compares or auditions several related controls. Keep the active recipe’s controls visible together at native size, Back in the header and audition or commit actions at the bottom. Keep path tabs accessible when editing multiple paths. Allow scrolling when the keyboard or a smaller display reduces available space. |
| Dialogs | Use a centered panel up to 560 dp wide (602 dp for SIFT’s multi-control editors). Give it 16 dp side insets, 10 dp above the title and 8 dp below the footer. Use a 16 sp medium heading, a fine divider and a fixed action row. Keep the list or body scrollable when space is limited. |

The native implementations are available in [parameter fields](src/com/s3g/midixy/RoutParameterField.java), [envelope and engine editing](src/com/s3g/midixy/RoutDrumEditor.java), [FX](src/com/s3g/midixy/RoutFxEditor.java), [sound browsing](src/com/s3g/midixy/RoutSoundBrowser.java), [mixer controls](src/com/s3g/midixy/RoutMixerControl.java), [Output layout](src/com/s3g/midixy/ThorOutputLayout.java) and [dialogs](src/com/s3g/midixy/RoutDialog.java).

### Floating windows and Settings

Give the window one dark surface and one quiet frame. Use the mixer hairline for its frame, dividers and slider rail (0.65 dp rounded to the nearest physical pixel, minimum 1 px). Dim the underlying screen by 36%. The body sits between the fixed heading and action row. A narrow screen or the on-screen keyboard must leave the actions reachable.

Use plain rows for settings and lists. Keep a check or state label on the current choice, a mint outline on keyboard focus and a subtle fill during a press. For a continuous sound or timing parameter, use an engine parameter box. Place an 11 sp uppercase name above the 16 sp value and unit, then a 2 dp rail and 4 × 19 dp thumb inside a 40 dp slider target. Give the box a 9 dp horizontal inset and related boxes a 5 dp gutter. Keep exact numeric entry where supported. Show the center of a bipolar range and keep the D-pad increment in the parameter’s units where practical. A stored choice has a visible current selection, and a filename has a text field. Keep the existing 44–48 dp choice and command targets. Center the primary footer label above a 24 dp accent rule. Secondary actions use plain text. Preserve the established header and transport sizes in full-screen editors.

In Wi-Fi File Sharing, place the selectable address and pairing code on separate lines. **Done** is the rightmost primary action and keeps the service running. **Stop sharing** is secondary. A transfer inbox or other app-specific action may precede those two buttons.

### Mixer drawing

FIZR is the reference for the strip drawing. Use a dark face (`#181C19`) with a fine divider on the left. Give the output strip and the selected bank in Bank Mix the panel face (`#1D231E`). On the 960 × 540 canvas, draw the fader rail about 1.2 units wide, the active level 1.6 units wide, and the horizontal handle about 2.8 units high. At 0, 50 and 100 percent use longer tick marks. Keep the full strip control area available to touch.

For pan, sends and channel EQ, draw an open arc with a radial pointer. Pan and EQ gain start their value arcs at center. A send starts at the low end. Preserve lane colors, a separate live modulation mark where available, and distinct focus and adjustment outlines. Mute and solo use the existing labeled switches.

On FIZR’s Wires page, draw an audio trace for GAIN. For MOD, keep the cable fixed and fade its full length with the magnitude of the live route gain. Retain a faint trace when a connected route closes. Color identifies the signed modulation assignment, while the selected ports and line weight identify the route being edited. Use this distinction wherever the same connections show audio and a control signal.

## Thor pixel reference

Measurements are in **physical display pixels**, relative to the top-left of the full-screen capture. Each range includes its first pixel and excludes its end. “Face” describes the interior fill. “Outer” includes the border. Implement scalable layouts in dp or canvas coordinates; use these numbers to compare a render at Thor’s native resolution.

| Upper display · 1920 × 1080 | X | Y |
| --- | --- | --- |
| Child-editor Back, outer | 1560–1860 | 41–147 |
| Header divider | 60–1860 | 152–154 |
| Mix/Sends strip area | 60–1860 | 154–1044 |
| Sound browser engine selector, face | 62–1858 | 163–260 |
| Sound browser audition row, face | By action count | 945–1042 |
| Amp graph, with helpers visible | 60–1860 | 269–735 |
| Amp parameter row, face | By parameter count | 749–890 |
| Engine footer actions, face | By action count | 945–1042 |
| Chains action row / transport row | Within 60–1860 | 175–272 / 305–416 |
| Output cards, outer | 48–636, 656–1244, 1264–1852 | 432–588, 634–790 |

The envelope reference is for the wide amp page with its helper row visible. Filter and sample-specific tools can change the space available to the graph. Keep the footer anchored when changing pages.

| Lower display · 1240 × 1080 | X | Y |
| --- | --- | --- |
| Setup selected underline in the seven-tab header | 709–864 | 111–116 |
| First action row below the playheads on every primary tab | Within 42–1198 | 503–600 |
| Setup action rows | Within 42–1198 | 503–600, 633–730, 763–860 |
| Bank chooser rows / mode row | Within 42–1198 | 503–600, 624–721 / 754–851 |
| Scene actions | Within 42–1198 | 503–600 |
| Output button on the FX page | First action column | 770–867 |
| Undo / Redo / Clipboard | 494–617, 629–752, 764–975 | 969–1066 |

At 1240 × 1080 the playhead buttons end at y = 468 and the next action begins at y = 503. Use the same 35 px gap on every primary tab, including the Bank picker and MIDI CC. Place readouts, empty-state messages and scene slots below the first action row.

## Checking a new screen

1. Capture both displays at native resolution with the same page, helper setting and comparable content in each app. Include an empty state if content can change the layout.
2. Compare title and value baselines, outer edges, button interiors and gaps. Overlay the original-size captures or toggle between them. Compare the common columns and rows when lane counts differ.
3. Test touch and D-pad focus at the measured bounds, including removed controls. On a tabbed surface, switch between views directly and then return to Grid. On an editor, exercise its Back or Cancel action.
4. For a regression, keep an assertion for the visible pixels and another for the resulting touch action. TRKR’s hardware check covers editor headers, tabbed surfaces, transport and navigation. [TRKR panel checks](https://github.com/s3g/s3g-trkr/blob/main/tests/android/PanelNavigationCheck.java)
