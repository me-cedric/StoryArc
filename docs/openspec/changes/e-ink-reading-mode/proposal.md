# E-ink reading mode (Android)

## Why

An e-ink screen redraws slowly and ghosts. A page curl, a slide, a cross-dissolve or a fading
toolbar leaves traces and costs battery. Grey text is hard to read there. Reduced motion
already turns Curl and Slide into Fast fade, and Fast fade is still a dissolve.

Checked in the source first (`rtk proxy grep -rn`, both apps): no e-ink setting exists on
either platform. The pieces that exist and are reused:

- `TransitionChoices` (`core/model`) decides what turn runs, and keeps the stored choice.
- `ThemePreset.BOLD` is the existing high-contrast reading theme: near-black on near-white,
  heavier weight, no grey text.
- `ReaderAppearance.linkedPreset` already puts a theme in force without storing it.
- `LocalTapTurnsPages` already carries an app setting into the comic reader.

## What changes

- One Android setting, "E-ink screen", off by default, in Settings under Reading.
- On: a page turn runs with no animation (Slide, drawn as an instant swap). Curl and Fast fade
  are listed as unavailable with the reason named, as for reduced motion. The stored choice is
  not overwritten. A continuous scroll choice stays.
- On: the reader chrome appears and disappears with no fade.
- On: the EPUB reader uses the Bold reading theme, without storing it.
- The setting is a manual switch. No device detection by vendor name. It is not synced:
  it describes one screen.

## Non-goals

- iOS. There is no iOS device with an e-ink screen, so iOS gets no counterpart.
- A new transition mode or a new reading theme.
- Detecting e-ink hardware. No documented Android API reports it.
- Refresh control for a vendor's e-ink driver.
- Removing the pager's own settle motion after a finger swipe in the comic reader.

## Capabilities

Modified: `page-transitions`.
