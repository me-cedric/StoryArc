## ADDED Requirements

### Requirement: Story so far

On a device with an on-device system language model, the app SHALL offer a short recap of a
reflowable publication up to the current position. The recap SHALL be made on the device.
The app SHALL NOT make a network call for it, SHALL NOT use a model that runs outside the
device, and SHALL NOT record analytics about it. The model SHALL receive only text from the
start of the publication up to the current position, never text after it.

The app SHALL offer the recap on request from the reader menu. It SHALL also offer it once,
when the publication opens after the reader was away from it for 7 days or more. The recap
SHALL show in a system sheet as plain text, labelled as made on this device and possibly
wrong. When the recap covers only the most recent part of the text, the sheet SHALL say so.

The app MAY keep the recap on the device so that the same position does not need the model
again. Clearing reading history SHALL delete it.

When the model is unavailable, the menu entry and the offer SHALL be absent, and the app
SHALL NOT report an error.

#### Scenario: Recap on request
- **WHEN** the model is available and a reader chooses *Story so far* in the reader menu
- **THEN** a sheet shows a recap of the story up to the reader's position
- **AND** the sheet says the recap was made on this device and may be wrong

#### Scenario: Offered after a long gap
- **WHEN** the model is available and the reader opens a publication they last read 7 days ago or more
- **THEN** the app offers the recap once, and the reader can decline

#### Scenario: Short gap
- **WHEN** the reader last read the publication less than 7 days ago
- **THEN** the app does not offer the recap on opening, and the menu entry is still there

#### Scenario: No spoilers
- **WHEN** a recap is made at a position
- **THEN** no text after that position is sent to the model

#### Scenario: A long book
- **WHEN** the text up to the position is longer than the model can use
- **THEN** the recap covers the most recent part of that text
- **AND** the sheet says it covers only the most recent part

#### Scenario: Model unavailable
- **WHEN** the device has no available on-device model
- **THEN** the menu has no *Story so far* entry and no offer is made
- **AND** no error is shown

#### Scenario: Reading history cleared
- **WHEN** the reader clears reading history
- **THEN** every stored recap is deleted
