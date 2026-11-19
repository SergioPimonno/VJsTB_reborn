; Установщик AVE_ToolBox (Inno Setup 6.1+). План — docs/next-version/INSTALLER.md.
; Сборка: installer\build-installer.ps1. Для отдельного тестового экземпляра задать TestInstallDir и AppImageDir.
;
; Решения пользователя 2026-11-13: установка на пользователя по умолчанию (без админа, %LOCALAPPDATA%\Programs), «для всех»
; — опцией в диалоге; без подписи кода; ffmpeg докачивается установщиком (с проверкой SHA-256, список зеркал);
; базовый комплект обязателен, остальное — компоненты; портативный режим — задачей (portable.flag, данные в папке data).

#ifndef AppVersion
  #define AppVersion "3.0"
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

[Setup]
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
AppId={{9F3C2B1A-6D4E-4B7A-8C21-5A0E7D3F4B19}
AppName=AVE_ToolBox
DefaultDirName={autopf}\AVE_ToolBox
DefaultGroupName=AVE_ToolBox
OutputBaseFilename=AVE_ToolBox_{#AppVersion}_setup
#define Launcher "AVE_ToolBox"
PrivilegesRequiredOverridesAllowed=dialog
#endif
AppVersion={#AppVersion}
AppPublisher=AVE
OutputDir=..\dist
Compression=lzma2
SolidCompression=yes
PrivilegesRequired=lowest
WizardStyle=modern
DisableProgramGroupPage=yes
UninstallDisplayIcon={app}\{#Launcher}.exe

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[CustomMessages]
russian.AveFull=Полная установка
english.AveFull=Full installation
russian.AveCompact=Только основной комплект
english.AveCompact=Base components only
russian.AveCustom=Выборочная установка
english.AveCustom=Custom installation
russian.AveBase=Основной комплект (Сетап, Питание, Сигнал, Генерация масок, Вывод, Библиотеки, импорт, облако)
english.AveBase=Base components (Setup, Power, Signal, Mask generation, Output, libraries, import and cloud)
russian.AveScene3d=3D-сцена — экраны, маски, камеры и экспорт превью
english.AveScene3d=3D scene — screens, masks, cameras and preview export
russian.AveStructure=Наземный конструктив (башни, изогнутые и напольные экраны)
english.AveStructure=Ground support structures (towers, curved screens and floor screens)
russian.AveReceivers=Приёмные карты и блоки питания модульных экранов
english.AveReceivers=Receiving cards and power supplies for modular screens
russian.AvePlanner=Планер пультовой
english.AvePlanner=Control room planner
russian.AveVehicle=Калькулятор транспорта
english.AveVehicle=Transport calculator
russian.AveContentPreview=Контент превью — таймлайн, слои и маппинги (для видео загружается ffmpeg)
english.AveContentPreview=Content preview — timeline, layers and mappings (downloads ffmpeg for video)
russian.AveContentTz=ТЗ на контент — шаблоны, экспорт Word и PDF
english.AveContentTz=Content brief — templates and Word/PDF export
russian.AveThemeDesigner=Конструктор темы
english.AveThemeDesigner=Theme designer
russian.AveAgentVisualizer=Курсоры агентов (для работы нужен Внешний API)
english.AveAgentVisualizer=Agent cursors (requires the External API)
russian.AveExternalApi=Внешний API — ИИ-агенты, n8n, скрипты (локально, по токену)
english.AveExternalApi=External API — AI agents, n8n and scripts (local access with a token)
russian.AveDesktopicon=Ярлык на рабочем столе
english.AveDesktopicon=Create a desktop shortcut
russian.AvePortable=Портативный режим: хранить настройки и проекты рядом с программой (папка data)
english.AvePortable=Portable mode: store settings and projects alongside the application (data folder)
russian.AveLaunch=Запустить AVE_ToolBox
english.AveLaunch=Launch AVE_ToolBox
russian.AveDownloadTitle=Скачивание компонентов
english.AveDownloadTitle=Downloading components
russian.AveDownloadBody=Загружается ffmpeg для модуля «Контент превью»…
english.AveDownloadBody=Downloading ffmpeg for Content preview…
russian.AveDownloadError=Не удалось скачать ffmpeg (нет сети или источник недоступен). Видео в слоях не будет работать, пока ffmpeg не установлен (папка ffmpeg рядом с программой или в PATH). Продолжить установку?
english.AveDownloadError=Could not download ffmpeg. To play video in layers, install ffmpeg in the ffmpeg folder alongside the application or add it to PATH. Continue installation?
russian.AveDownloadLog=Источник ffmpeg недоступен (%1): %2
english.AveDownloadLog=Could not download ffmpeg from %1: %2

[Types]
Name: "full"; Description: "{cm:AveFull}"
Name: "compact"; Description: "{cm:AveCompact}"
Name: "custom"; Description: "{cm:AveCustom}"; Flags: iscustom

[Components]
Name: "base"; Description: "{cm:AveBase}"; Types: full compact custom; Flags: fixed
Name: "scene3d"; Description: "{cm:AveScene3d}"; Types: full
Name: "structure"; Description: "{cm:AveStructure}"; Types: full
Name: "receivers"; Description: "{cm:AveReceivers}"; Types: full
Name: "planner"; Description: "{cm:AvePlanner}"; Types: full
Name: "vehicle"; Description: "{cm:AveVehicle}"; Types: full
Name: "content_preview"; Description: "{cm:AveContentPreview}"; Types: full
Name: "content_tz"; Description: "{cm:AveContentTz}"; Types: full
Name: "theme_designer"; Description: "{cm:AveThemeDesigner}"; Types: full
Name: "agent_visualizer"; Description: "{cm:AveAgentVisualizer}"; Types: full

Name: "external_api"; Description: "{cm:AveExternalApi}"; Types: full compact

[Tasks]
#ifndef TestInstallDir
Name: "desktopicon"; Description: "{cm:AveDesktopicon}"; Flags: unchecked
Name: "portable"; Description: "{cm:AvePortable}"; Flags: unchecked
#endif

[Files]
#ifdef TestInstallDir
Source: "{#AppImageDir}\{#Launcher}.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#AppImageDir}\app\*"; DestDir: "{app}\app"; Flags: recursesubdirs ignoreversion
Source: "{#AppImageDir}\runtime\*"; DestDir: "{app}\runtime"; Flags: recursesubdirs ignoreversion
#else
Source: "{#AppImageDir}\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion; Components: base
#endif

[Icons]
#ifndef TestInstallDir
Name: "{group}\AVE_ToolBox"; Filename: "{app}\AVE_ToolBox.exe"
Name: "{autodesktop}\AVE_ToolBox"; Filename: "{app}\AVE_ToolBox.exe"; Tasks: desktopicon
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
  S := ModuleLine('scene3d', 'scene3d') + ModuleLine('structure', 'structure') + ModuleLine('receivers', 'receivers') +
       ModuleLine('planner', 'planner') + ModuleLine('vehicle', 'vehicle') + ModuleLine('content_preview', 'content_preview') +
       ModuleLine('content_tz', 'content_tz') + ModuleLine('theme_designer', 'theme_designer') +
       ModuleLine('agent_visualizer', 'agent_visualizer') + ModuleLine('external_api', 'external_api');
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
#ifndef TestInstallDir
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
