; First step only: launch the appropriate complete installer. No shared installation/uninstaller.
#ifndef PackagesDir
  #error PackagesDir is required
#endif
#ifndef AppVersion
  #define AppVersion "3.0.1"
#endif
#ifndef ChildSuffix
  #define ChildSuffix ""
#endif
[Setup]
AppName=Audio Video Toolbox
AppVersion={#AppVersion}
AppId=AudioVideoToolboxSelector
CreateAppDir=no
Uninstallable=no
PrivilegesRequired=lowest
DisableProgramGroupPage=yes
DisableReadyPage=yes
DisableFinishedPage=yes
WizardStyle=modern
SetupIconFile=..\packaging\icon-main.ico
OutputBaseFilename=AudioVideo_Toolbox_{#AppVersion}{#ChildSuffix}_setup
Compression=lzma2
SolidCompression=yes
[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"
[CustomMessages]
russian.RoleTitle=Выберите приложение
english.RoleTitle=Choose your application
russian.RoleDescription=Для какой работы устанавливается Toolbox?
english.RoleDescription=What will you use Toolbox for?
russian.RoleBody=На следующем шаге откроется установщик выбранного приложения.
english.RoleBody=The selected application installer opens in the next step.
russian.Manager=Менеджер — AVM_Toolbox
english.Manager=Manager — AVM_Toolbox
russian.Engineer=Инженер — AVE_ToolBox
english.Engineer=Engineer — AVE_ToolBox
russian.OpenInstaller=Далее
english.OpenInstaller=Next
russian.LaunchFailed=Не удалось запустить установщик.
english.LaunchFailed=Could not start the installer.
[Files]
Source: "{#PackagesDir}\AVM_Toolbox_{#AppVersion}{#ChildSuffix}_setup.exe"; Flags: dontcopy
Source: "{#PackagesDir}\AVE_ToolBox_{#AppVersion}{#ChildSuffix}_setup.exe"; Flags: dontcopy
[Code]
var
  RolePage: TInputOptionWizardPage;
  FinishedChild: Boolean;

procedure InitializeWizard;
begin
  RolePage := CreateInputOptionPage(wpWelcome, CustomMessage('RoleTitle'),
    CustomMessage('RoleDescription'), CustomMessage('RoleBody'), True, False);
  RolePage.Add(CustomMessage('Manager'));
  RolePage.Add(CustomMessage('Engineer'));
  RolePage.SelectedValueIndex := 0;
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if CurPageID = RolePage.ID then
    WizardForm.NextButton.Caption := CustomMessage('OpenInstaller');
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  FileName: String;
  ResultCode: Integer;
begin
  Result := True;
  if CurPageID <> RolePage.ID then Exit;
  Result := False;
  if RolePage.SelectedValueIndex = 0 then FileName := 'AVM_Toolbox_{#AppVersion}{#ChildSuffix}_setup.exe'
  else FileName := 'AVE_ToolBox_{#AppVersion}{#ChildSuffix}_setup.exe';
  ExtractTemporaryFile(FileName);
  WizardForm.Enabled := False;
  WizardForm.Hide;
  try
    if Exec(ExpandConstant('{tmp}\') + FileName, '/LANG=' + ActiveLanguage, '',
      SW_SHOWNORMAL, ewWaitUntilTerminated, ResultCode) then
    begin
      { A completed or cancelled child owns the whole installation flow. }
      FinishedChild := True;
      Result := True;
    end
    else MsgBox(CustomMessage('LaunchFailed'), mbError, MB_OK);
  finally
    WizardForm.Enabled := True;
    if not FinishedChild then WizardForm.Show;
  end;
end;

procedure CancelButtonClick(CurPageID: Integer; var Cancel, Confirm: Boolean);
begin
  if FinishedChild then Confirm := False;
end;
