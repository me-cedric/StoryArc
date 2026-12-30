## ADDED Requirements

### Requirement: A picked folder is a folder

A folder that the reader picks as a library folder SHALL be added as a library folder, whatever
the state of the picker when it answers. A directory SHALL never be offered to the importer
for single files.

#### Scenario: Adding a folder on iOS
- **WHEN** the reader picks a folder in the document picker and the picker reports its answer
- **THEN** the folder is added as a library folder and is scanned
- **AND** this holds whether the picker reports its answer before or after it closes

#### Scenario: A folder cannot be added
- **WHEN** the picked folder cannot be opened or its access cannot be kept
- **THEN** the app says that the folder could not be added and why, in words that name the folder
- **AND** the message does not say that a file cannot be opened, because the reader did not pick a file

#### Scenario: A file picked for import
- **WHEN** the reader picks a single file to import
- **THEN** the file is copied as before, and a folder never takes this path

### Requirement: Items that a provider has not downloaded

A folder library that lives on a storage provider SHALL list the items the provider holds but
has not yet put on the device, and SHALL fetch one when the reader opens it.

#### Scenario: A placeholder in a folder
- **WHEN** a library folder holds an item that the provider has not downloaded
- **THEN** the item appears in the library, marked as not yet on this device
- **AND** a scan does not drop it as hidden

#### Scenario: Opening a placeholder
- **WHEN** the reader opens such an item
- **THEN** the app asks the provider for the file, shows the progress in the activity list, and opens the item when it is complete

#### Scenario: The provider is offline
- **WHEN** the provider cannot deliver the file because the device is offline
- **THEN** the app says that the file is not on the device and that it needs a connection
- **AND** the library stays browsable and the other items stay readable
