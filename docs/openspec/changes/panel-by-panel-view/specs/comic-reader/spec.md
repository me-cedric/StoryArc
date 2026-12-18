## ADDED Requirements

### Requirement: Panel-by-panel view

The comic reader SHALL offer one setting, off by default, that moves the reader through the
panels of a page in reading order, each shown as large as the screen allows. The panels SHALL
be found on the device from the page image, with no network use and no model.

#### Scenario: Setting is off
- **WHEN** the panel-by-panel setting is off
- **THEN** every page shows whole and every turn moves one page, as without the feature
- **AND** no panel detection runs

#### Scenario: Opening a page
- **WHEN** the setting is on and a page with two or more detected panels opens by a forward turn
- **THEN** the first panel in reading order is shown, magnified to fill the screen

#### Scenario: Stepping forward
- **WHEN** the setting is on and the reader turns forward by a tap zone, a key, a volume button, a controller or a screen reader action
- **THEN** the next panel in reading order is shown
- **AND** after the last panel the next page opens on its first panel

#### Scenario: Stepping back
- **WHEN** the setting is on and the reader turns backward
- **THEN** the previous panel is shown
- **AND** before the first panel the previous page opens on its last panel

#### Scenario: Reading direction
- **WHEN** a page is read right to left
- **THEN** panels in one row are ordered from right to left
- **AND** rows are ordered from top to bottom

#### Scenario: No panels found
- **WHEN** detection finds one panel, finds none, fails or runs past its time limit
- **THEN** the page shows whole and a turn moves one page

#### Scenario: Motion
- **WHEN** the move to a panel runs and reduced motion is on, or the Android e-ink setting is on
- **THEN** the panel changes with no animation

#### Scenario: Modes without panel view
- **WHEN** the reader is in Curl, in a scroll mode, over a two-page spread, or on a PDF
- **THEN** the page shows whole

#### Scenario: Detection input
- **WHEN** a page is analysed
- **THEN** only a reduced greyscale copy of the already decoded page is read
- **AND** the copy has a fixed upper size, whatever the page size
- **AND** a malformed or oversize input gives no panels
