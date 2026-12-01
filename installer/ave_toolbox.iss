; Установщик AVE_ToolBox (Inno Setup 6.1+). План — docs/next-version/INSTALLER.md.
; Сборка: installer\build-installer.ps1. Для отдельного тестового экземпляра задать TestInstallDir и AppImageDir.
;
; Решения пользователя 2026-11-13: установка на пользователя по умолчанию (без админа, %LOCALAPPDATA%\Programs), «для всех»
; — опцией в диалоге; без подписи кода; ffmpeg докачивается установщиком (с проверкой SHA-256, список зеркал);
; базовый комплект обязателен, остальное — компоненты; портативный режим — задачей (portable.flag, данные в папке data).

#ifndef AppVersion
  #define AppVersion "3.0.1"
#endif
#ifndef AppImageDir
  #define AppImageDir "..\dist\AVE_ToolBox"
#endif
#ifndef FfmpegSha256
  #define FfmpegSha256 "EFFD59C96A6B9D76DF23E0356E2D15E41E5354F1E996061B4EAB095D904EE976"
#endif
#ifndef FfmpegUrl1
  #define FfmpegUrl1 "https://github.com/SergioPimonno/ave-toolbox-components/releases/download/ffmpeg-8.1/ffmpeg-8.1-win64-lgpl-shared.zip"
#endif
#ifndef FfmpegUrl2
  #define FfmpegUrl2 "https://ledschemedesigner.ru:8443/components/ffmpeg-8.1-win64-lgpl-shared.zip"
#endif

#ifdef ManagerInstall
  #define ProductName "AVM_Toolbox"
  #define ProductAppId "{{BF7B115F-18B8-4776-A96F-520F64836245}"
  #define ReviewAppId "{{A99C47A7-1DC2-407D-B279-F07F26E6360B}"
  #define ProfileName "manager"
  #define ProductIcon "..\packaging\icon-avm.ico"
#else
  #define ProductName "AVE_ToolBox"
  #define ProductAppId "{{9F3C2B1A-6D4E-4B7A-8C21-5A0E7D3F4B19}"
  #define ReviewAppId "{{B081DFEC-4BDA-4D4E-B950-446B81FBB428}"
  #define ProfileName "engineer"
  #define ProductIcon "..\packaging\icon-main.ico"
#endif

[Setup]
#ifdef ReviewInstall
AppId={#ReviewAppId}
AppName={#ProductName} Review
DefaultDirName={localappdata}\Programs\{#ProductName}_Review
UsePreviousAppDir=no
DisableDirPage=no
DefaultGroupName={#ProductName} Review
OutputBaseFilename={#ProductName}_{#AppVersion}_review_setup
#define Launcher ProductName
#else
#ifdef TestInstallDir
AppId={{89713A58-BC36-410F-9173-DD20878F7CDA}
AppName=AVE_ToolBox test
DefaultDirName={#TestInstallDir}
UsePreviousAppDir=no
DisableDirPage=yes
DefaultGroupName=AVE_ToolBox test
OutputBaseFilename=AVE_ToolBox_{#AppVersion}_test_setup
#define Launcher "AVE_ToolBox_test"
#else
AppId={#ProductAppId}
AppName={#ProductName}
DefaultDirName={autopf}\{#ProductName}
DefaultGroupName={#ProductName}
OutputBaseFilename={#ProductName}_{#AppVersion}_setup
#define Launcher ProductName
PrivilegesRequiredOverridesAllowed=dialog
#endif
#endif
AppVersion={#AppVersion}
AppPublisher=AVE
OutputDir=..\dist
Compression=lzma2
SolidCompression=yes
PrivilegesRequired=lowest
WizardStyle=modern
SetupIconFile={#ProductIcon}
DisableProgramGroupPage=yes
UninstallDisplayIcon={app}\{#Launcher}.exe

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[CustomMessages]
russian.AveFull=Стандартная установка
english.AveFull=Standard installation
russian.AveCompact=Только основной комплект
english.AveCompact=Base components only
russian.AveCustom=Выборочная установка
english.AveCustom=Custom installation
russian.AveBase=Экраны, библиотеки и документы
english.AveBase=Screens, libraries and documents
russian.AveScene3d=3D-сцена
english.AveScene3d=3D scene
russian.AveStructure=Калькуляторы конструктива и пола
english.AveStructure=Ground support and floor calculators
russian.AveReceivers=Приёмные карты и блоки питания модульных экранов
english.AveReceivers=Receiving cards and power supplies for modular screens
russian.AvePlanner=Планер пультовой
english.AvePlanner=Control room planner
russian.AveVehicle=Калькулятор транспорта
english.AveVehicle=Transport calculator
russian.AveContentPreview=Предпросмотр контента
english.AveContentPreview=Content preview
russian.AveContentTz=ТЗ на контент
english.AveContentTz=Content brief
russian.AveThemeDesigner=Конструктор темы
english.AveThemeDesigner=Theme designer
russian.AveAgentVisualizer=Курсоры агентов
english.AveAgentVisualizer=Agent cursors
russian.AveExternalApi=Внешний API
english.AveExternalApi=External API
russian.AveDesktopicon=Ярлык на рабочем столе
english.AveDesktopicon=Create a desktop shortcut
russian.AvePortable=Портативный режим: хранить настройки и проекты рядом с программой (папка data)
english.AvePortable=Portable mode: store settings and projects alongside the application (data folder)
russian.AveLaunch=Запустить {#ProductName}
english.AveLaunch=Launch {#ProductName}
russian.AveDownloadTitle=Скачивание компонентов
english.AveDownloadTitle=Downloading components
russian.AveDownloadBody=Загружается ffmpeg для модуля «Контент превью»…
english.AveDownloadBody=Downloading ffmpeg for Content preview…
russian.AveDownloadError=Не удалось скачать ffmpeg (нет сети или источник недоступен). Видео в слоях не будет работать, пока ffmpeg не установлен (папка ffmpeg рядом с программой или в PATH). Продолжить установку?
english.AveDownloadError=Could not download ffmpeg. To play video in layers, install ffmpeg in the ffmpeg folder alongside the application or add it to PATH. Continue installation?
russian.AveDownloadLog=Источник ffmpeg недоступен (%1): %2
english.AveDownloadLog=Could not download ffmpeg from %1: %2

russian.AveManager=Стандартная установка
english.AveManager=Standard installation
russian.AveWiring=Расключение питания и сигнала
english.AveWiring=Power and signal wiring
russian.AveMasks=Генерация масок
english.AveMasks=Mask generation

[Types]
#ifdef ManagerInstall
Name: "manager"; Description: "{cm:AveManager}"
#else
Name: "full"; Description: "{cm:AveFull}"
#endif
Name: "custom"; Description: "{cm:AveCustom}"; Flags: iscustom

[Components]
#ifdef ManagerInstall
Name: "base"; Description: "{cm:AveBase}"; Types: manager custom; Flags: fixed
Name: "structure"; Description: "{cm:AveStructure}"; Types: manager custom; Flags: fixed
Name: "vehicle"; Description: "{cm:AveVehicle}"; Types: manager custom; Flags: fixed
Name: "content_tz"; Description: "{cm:AveContentTz}"
Name: "external_api"; Description: "{cm:AveExternalApi}"; Types: manager
#else
Name: "base"; Description: "{cm:AveBase}"; Types: full custom; Flags: fixed
Name: "wiring"; Description: "{cm:AveWiring}"; Types: full custom; Flags: fixed
Name: "masks"; Description: "{cm:AveMasks}"; Types: full custom; Flags: fixed
Name: "scene3d"; Description: "{cm:AveScene3d}"; Types: full custom; Flags: fixed
Name: "structure"; Description: "{cm:AveStructure}"; Types: full custom; Flags: fixed
Name: "receivers"; Description: "{cm:AveReceivers}"; Types: full custom; Flags: fixed
Name: "vehicle"; Description: "{cm:AveVehicle}"; Types: full custom; Flags: fixed
Name: "planner"; Description: "{cm:AvePlanner}"; Types: full
Name: "content_preview"; Description: "{cm:AveContentPreview}"; Types: full
Name: "content_tz"; Description: "{cm:AveContentTz}"; Types: full
Name: "theme_designer"; Description: "{cm:AveThemeDesigner}"; Types: full
Name: "agent_visualizer"; Description: "{cm:AveAgentVisualizer}"; Types: full
Name: "external_api"; Description: "{cm:AveExternalApi}"; Types: full
#endif

[Tasks]
#if !Defined(TestInstallDir)
Name: "desktopicon"; Description: "{cm:AveDesktopicon}"
#ifndef ReviewInstall
Name: "portable"; Description: "{cm:AvePortable}"; Flags: unchecked
#endif
#endif

[Files]
Source: "{#AppImageDir}\{#Launcher}.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#AppImageDir}\app\*"; DestDir: "{app}\app"; Flags: recursesubdirs ignoreversion
Source: "{#AppImageDir}\runtime\*"; DestDir: "{app}\runtime"; Flags: recursesubdirs ignoreversion

[Icons]
#if !Defined(TestInstallDir)
#ifdef ReviewInstall
Name: "{group}\{#ProductName} Review"; Filename: "{app}\{#Launcher}.exe"
Name: "{autodesktop}\{#ProductName} Review"; Filename: "{app}\{#Launcher}.exe"; Tasks: desktopicon
#else
Name: "{group}\{#ProductName}"; Filename: "{app}\{#Launcher}.exe"
Name: "{autodesktop}\{#ProductName}"; Filename: "{app}\{#Launcher}.exe"; Tasks: desktopicon
#endif
#endif

[Run]
Filename: "{app}\{#Launcher}.exe"; Description: "{cm:AveLaunch}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; пользовательские данные (~/.led-scheme) и портативную папку data при удалении НЕ трогаем
Type: filesandordirs; Name: "{app}\ffmpeg"
Type: files; Name: "{app}\modules.properties"
Type: files; Name: "{app}\portable.flag"

[Code]
var
  DownloadPage: TDownloadWizardPage;

#ifdef ReviewInstall
function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := '';
  if FileExists(ExpandConstant('{app}\AVE_ToolBox.exe')) or
     FileExists(ExpandConstant('{app}\AVM_Toolbox.exe')) or
     FileExists(ExpandConstant('{app}\app\{#Launcher}.cfg')) then
    Result := 'Choose a new empty folder for this review installation.';
end;
#endif

function ModuleLine(Id, Comp: String): String;
begin
  if WizardIsComponentSelected(Comp) then
    Result := Id + '=true' + #13#10
  else
    Result := Id + '=false' + #13#10;
end;

procedure WriteModulesFile;
var
  S: String;
begin
  S := ModuleLine('wiring', 'wiring') + ModuleLine('masks', 'masks') + ModuleLine('scene3d', 'scene3d') + ModuleLine('structure', 'structure') + ModuleLine('receivers', 'receivers') +
       ModuleLine('planner', 'planner') + ModuleLine('vehicle', 'vehicle') + ModuleLine('content_preview', 'content_preview') +
       ModuleLine('content_tz', 'content_tz') + ModuleLine('theme_designer', 'theme_designer') +
       ModuleLine('agent_visualizer', 'agent_visualizer') + ModuleLine('external_api', 'external_api');
  S := S + 'profile={#ProfileName}' + #13#10;
  if ActiveLanguage = 'english' then
    S := S + 'installer.language=en' + #13#10
  else
    S := S + 'installer.language=ru' + #13#10;
  SaveStringToFile(ExpandConstant('{app}\modules.properties'), S, False);
end;

function OnDownloadProgress(const Url, FileName: String; const Progress, ProgressMax: Int64): Boolean;
begin
  Result := True;
end;

procedure InitializeWizard;
begin
  WizardForm.TypesCombo.Visible := False;
  DownloadPage := CreateDownloadPage(CustomMessage('AveDownloadTitle'), CustomMessage('AveDownloadBody'), @OnDownloadProgress);
end;

function TryDownload(const Url: String): Boolean;
begin
  Result := False;
  DownloadPage.Clear;
  DownloadPage.Add(Url, 'ffmpeg.zip', '{#FfmpegSha256}');
  DownloadPage.Show;
  try
    try
      DownloadPage.Download;
      Result := True;
    except
      Log(FmtMessage(CustomMessage('AveDownloadLog'), [Url, GetExceptionMessage]));
    end;
  finally
    DownloadPage.Hide;
  end;
end;

function NextButtonClick(CurPageID: Integer): Boolean;
begin
  Result := True;
#ifdef ReviewInstall
  { The destination constant is initialized only after directory selection. }
  if CurPageID = wpReady then
  begin
    { PrepareToInstall rejects this target; do not download components first. }
    if FileExists(ExpandConstant('{app}\AVE_ToolBox.exe')) or
     FileExists(ExpandConstant('{app}\AVM_Toolbox.exe')) or
       FileExists(ExpandConstant('{app}\app\{#Launcher}.cfg')) then
      Exit;
  end;
#endif
  if (CurPageID = wpReady) and WizardIsComponentSelected('content_preview') then
  begin
    { список зеркал: первый недоступен или хеш не сошёлся — пробуем второй }
    if (not TryDownload('{#FfmpegUrl1}')) and (not TryDownload('{#FfmpegUrl2}')) then
      Result := MsgBox(CustomMessage('AveDownloadError'),
        mbConfirmation, MB_YESNO) = IDYES;
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  ResultCode: Integer;
  Zip, Dest: String;
begin
  if CurStep = ssPostInstall then
  begin
    WriteModulesFile;
#if !Defined(TestInstallDir) && !Defined(ReviewInstall)
    if WizardIsTaskSelected('portable') then
#endif
      SaveStringToFile(ExpandConstant('{app}\portable.flag'), '', False);
    Zip := ExpandConstant('{tmp}\ffmpeg.zip');
    Dest := ExpandConstant('{app}\ffmpeg');
    if WizardIsComponentSelected('content_preview') and FileExists(Zip) then
    begin
      ForceDirectories(Dest);
      Exec('powershell.exe', '-NoProfile -ExecutionPolicy Bypass -Command "Expand-Archive -LiteralPath ''' + Zip +
        ''' -DestinationPath ''' + Dest + ''' -Force"', '', SW_HIDE, ewWaitUntilTerminated, ResultCode);
    end;
  end;
end;
