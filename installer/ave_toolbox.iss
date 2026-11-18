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

[Types]
Name: "full"; Description: "Полная установка"
Name: "compact"; Description: "Только основной комплект"
Name: "custom"; Description: "Выборочная установка"; Flags: iscustom

[Components]
Name: "base"; Description: "Основной комплект (Сетап, Питание, Сигнал, Генерация масок, Вывод, Библиотеки, импорт, облако)"; Types: full compact custom; Flags: fixed
Name: "scene3d"; Description: "3D-сцена — экраны, маски, камеры и экспорт превью"; Types: full
Name: "structure"; Description: "Наземный конструктив (башни, изогнутые и напольные экраны)"; Types: full
Name: "receivers"; Description: "Приёмные карты и блоки питания модульных экранов"; Types: full
Name: "planner"; Description: "Планер пультовой"; Types: full
Name: "vehicle"; Description: "Калькулятор транспорта"; Types: full
Name: "content_preview"; Description: "Контент превью — таймлайн, слои и маппинги (для видео загружается ffmpeg)"; Types: full
Name: "content_tz"; Description: "ТЗ на контент — шаблоны, экспорт Word и PDF"; Types: full
Name: "agent_visualizer"; Description: "Курсоры агентов (для работы нужен Внешний API)"; Types: full

Name: "external_api"; Description: "Внешний API — ИИ-агенты, n8n, скрипты (локально, по токену)"; Types: full compact

[Tasks]
#ifndef TestInstallDir
Name: "desktopicon"; Description: "Ярлык на рабочем столе"; Flags: unchecked
Name: "portable"; Description: "Портативный режим: хранить настройки и проекты рядом с программой (папка data)"; Flags: unchecked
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
Filename: "{app}\{#Launcher}.exe"; Description: "Запустить AVE_ToolBox"; Flags: nowait postinstall skipifsilent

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
       ModuleLine('content_tz', 'content_tz') + ModuleLine('agent_visualizer', 'agent_visualizer') + ModuleLine('external_api', 'external_api');
  SaveStringToFile(ExpandConstant('{app}\modules.properties'), S, False);
end;

function OnDownloadProgress(const Url, FileName: String; const Progress, ProgressMax: Int64): Boolean;
begin
  Result := True;
end;

procedure InitializeWizard;
begin
  DownloadPage := CreateDownloadPage('Скачивание компонентов', 'Загружается ffmpeg для модуля «Контент превью»…', @OnDownloadProgress);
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
      Log('Источник ffmpeg недоступен (' + Url + '): ' + GetExceptionMessage);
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
      Result := MsgBox('Не удалось скачать ffmpeg (нет сети или источник недоступен). Видео в слоях не будет работать, ' +
        'пока ffmpeg не установлен (папка ffmpeg рядом с программой или в PATH). Продолжить установку?',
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
