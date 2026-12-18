; Inno Setup 6 script. packaging/build.py copies it next to the app, the icon and the licence, and runs it there.
#define AppName "DeckPad Pro"
[Setup]
AppId={{6F0C1D3E-5E0B-4B57-9C55-DECCADD0A001}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher=DeckPad Pro contributors
DefaultDirName={localappdata}\Programs\DeckPadPro
DisableProgramGroupPage=yes
; For the current user only, so it needs no administrator rights.
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir=out
OutputBaseFilename=DeckPadPro-{#AppVersion}-Setup
SetupIconFile=deckpad.ico
UninstallDisplayIcon={app}\DeckPadPro.exe
UninstallDisplayName={#AppName}
LicenseFile=LICENSE.txt
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
CloseApplications=no

[Tasks]
Name: autostart; Description: "Start DeckPad Pro when I sign in to Windows"; Check: not IsUpdate
Name: desktopicon; Description: "Create a desktop shortcut"; Flags: unchecked

[InstallDelete]
; An update must not leave files of the old version behind.
Type: filesandordirs; Name: "{app}\_internal"

[Files]
Source: "app\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\DeckPadPro.exe"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\DeckPadPro.exe"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "DeckPadPro"; ValueData: """{app}\DeckPadPro.exe"""; Tasks: autostart
; Also removes the entry when autostart was switched on later, inside DeckPad.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "DeckPadPro"; Flags: uninsdeletevalue dontcreatekey

[Run]
; After a normal setup: a checkbox on the last page. After a silent update: starts DeckPad again.
Filename: "{app}\DeckPadPro.exe"; Description: "Start DeckPad Pro"; Flags: nowait postinstall skipifsilent
Filename: "{app}\DeckPadPro.exe"; Flags: nowait; Check: IsRestartAfterUpdate

[UninstallRun]
Filename: "{app}\DeckPadPro.exe"; Parameters: "--quit"; RunOnceId: "quit"; Flags: waituntilterminated

[Code]
var
  Updating: Boolean;

function InitializeSetup(): Boolean;
begin
  Updating := RegKeyExists(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{6F0C1D3E-5E0B-4B57-9C55-DECCADD0A001}_is1');
  Result := True;
end;

{ An update leaves "Start with Windows" the way it is set in DeckPad. }
function IsUpdate(): Boolean;
begin
  Result := Updating;
end;

{ DeckPad passes /RESTARTAPP when it updates itself. }
function IsRestartAfterUpdate(): Boolean;
var
  I: Integer;
begin
  Result := False;
  for I := 1 to ParamCount do
    if CompareText(ParamStr(I), '/RESTARTAPP') = 0 then
      Result := True;
end;

{ Closes a running DeckPad, or its files could not be replaced. }
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
begin
  Result := '';
  if FileExists(ExpandConstant('{app}\DeckPadPro.exe')) then
    if Exec(ExpandConstant('{app}\DeckPadPro.exe'), '--quit', '', SW_HIDE, ewWaitUntilTerminated, Code) and (Code <> 0) then
      Result := 'DeckPad Pro is still running. Quit it from its icon next to the clock, then try again.';
end;
