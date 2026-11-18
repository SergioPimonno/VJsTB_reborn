# Аудит поверхности инженерного редактирования

Срез исходников: 2026-11-18. Генератор: `tools/api/audit-engineering-surface.py`.

Проанализировано UI-файлов: **217**; публичных объявлений AppModel: **497**; явных имён операций API в исходниках: **271**.

Это индекс доказательств для ручной проверки, **не процент готовности**. Совпадение имени метода в API означает только найденную ссылку; не доказывает покрытие перегрузок, всех аргументов, чтения результата, отмены или тестов. Ссылки на UI могут отсутствовать при вызове через helper. Сгенерированные/динамические операции, ссылки на методы `::` и методы других сервисов требуют отдельного ревью.

Целевые разделы и критерии: [FULL_ENGINEERING_PARITY.md](FULL_ENGINEERING_PARITY.md).

## Публичные действия и запросы модели

Повторные строки — перегрузки. Методы чтения оставлены: без них агент не сможет проверить правку.

| Метод | Строка AppModel | Найдено в UI | Найдено в API | Статус проверки полноты |
|---|---:|---|---|---|
| `holdNetworkEditor` | 206 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkCanvasPanel.java:1029`; `app/src/main/java/com/vjstb/ledscheme/ui/NetworkCanvasPanel.java:1044`; `app/src/main/java/com/vjstb/ledscheme/ui/NetworkCanvasPanel.java:1149` (+7) | — | Не проверено |
| `watchNetworkEditor` | 211 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkCanvasPanel.java:300` | — | Не проверено |
| `isNetworkEditorBusy` | 215 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/NetworkOps.java:43`; `core/src/main/java/com/vjstb/ledscheme/api/ops/NetworkOps.java:72` | Не проверено |
| `holdVehicleEditor` | 223 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:95`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadVisualizerDialog.java:119` | — | Не проверено |
| `isVehicleEditorOpen` | 229 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:74`; `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:111` | Не проверено |
| `snapshotForScene` | 257 | — | `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:21`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:88`; `app/src/main/java/com/vjstb/ledscheme/api/render/RoomVisualApiExtension.java:80` (+5) | Не проверено |
| `previewLibraryEdit` | 275 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:72` | Не проверено |
| `commitLibraryImport` | 287 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:30` | Не проверено |
| `addListener` | 366 | `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:48`; `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:101`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:98` (+47) | `core/src/main/java/com/vjstb/ledscheme/api/ApiRuntime.java:79` | Не проверено |
| `addLayoutListener` | 370 | `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerEditorPanel.java:210` | `core/src/main/java/com/vjstb/ledscheme/api/ApiRuntime.java:80` | Не проверено |
| `removeLayoutListener` | 371 | `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerEditorPanel.java:214` | — | Не проверено |
| `roomHistory` | 374 | `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerSession.java:102` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:36`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:82`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:91` (+1) | Не проверено |
| `removeListener` | 381 | `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:45`; `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:160`; `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanDialog.java:72` (+2) | — | Не проверено |
| `runBatch` | 447 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:698`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1420` | — | Не проверено |
| `runAtomicBatch` | 465 | — | `core/src/main/java/com/vjstb/ledscheme/api/ApiRuntime.java:229` | Не проверено |
| `runAtomicStageVizBatch` | 495 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:97` | Не проверено |
| `controlRoomLayouts` | 508 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:259` | — | Не проверено |
| `addControlRoomLayout` | 512 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:289` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:27` | Не проверено |
| `renameControlRoomLayout` | 520 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:302` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:29`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:31` | Не проверено |
| `duplicateControlRoomLayout` | 526 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:310` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:31` | Не проверено |
| `deleteControlRoomLayout` | 535 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:324` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:33` | Не проверено |
| `stageVizLayouts` | 544 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:353`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:356`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:485` | — | Не проверено |
| `addStageVizLayout` | 548 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:477`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:684` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:23` | Не проверено |
| `renameStageVizLayout` | 556 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:695` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:31`; `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:36` | Не проверено |
| `duplicateStageVizLayout` | 562 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:703` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:36` | Не проверено |
| `deleteStageVizLayout` | 571 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:713` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:39` | Не проверено |
| `projectionSurfaces` | 579 | — | — | Не проверено |
| `addProjectionSurface` | 583 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:699` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:27` | Не проверено |
| `duplicateProjectionSurface` | 592 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1232` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:56` | Не проверено |
| `updateProjectionSurface` | 602 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:457`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SurfaceInspectorPanel.java:323`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SurfaceInspectorPanel.java:399` (+4) | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:49`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:135` | Не проверено |
| `renameProjectionSurface` | 610 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1215`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SurfaceInspectorPanel.java:338` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:56`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:134` | Не проверено |
| `deleteProjectionSurface` | 616 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1417`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1425` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:61` | Не проверено |
| `groupSurfaces` | 652 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1206` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:65` | Не проверено |
| `addSurfacesToGroup` | 665 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1136`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1523` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:82` | Не проверено |
| `ungroupSurfaces` | 678 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1145`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1525` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:82` | Не проверено |
| `dissolveSurfaceGroups` | 687 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1194` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:86` | Не проверено |
| `renameSurfaceGroup` | 698 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1155` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:72` | Не проверено |
| `setSurfaceGroupColor` | 705 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1167` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:73` | Не проверено |
| `setSurfacesHiddenInSetup` | 717 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1111`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1192` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:75` | Не проверено |
| `setSurfaceGroupCollapsed` | 727 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:776` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:74` | Не проверено |
| `convertScreenToSurface` | 740 | — | — | Не проверено |
| `convertScreensToSurfaces` | 745 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1071` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:96` | Не проверено |
| `convertSurfaceToScreen` | 810 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1093` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:110` | Не проверено |
| `stageVizBeforeEdit` | 848 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:124`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:626` | — | Не проверено |
| `stageVizLayoutEdited` | 855 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:138`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:519`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:548` (+4) | — | Не проверено |
| `controlRoomLayoutEdited` | 861 | `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerSession.java:131`; `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerSession.java:227` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:36`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:84` | Не проверено |
| `flushPendingSave` | 880 | `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java:161` | — | Не проверено |
| `getWorkspace` | 898 | `app/src/main/java/com/vjstb/ledscheme/ui/AfterEffectsJsxWriter.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:293`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:369` (+199) | `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:21`; `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:22`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:91` (+87) | Не проверено |
| `getStore` | 902 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:912` | `app/src/main/java/com/vjstb/ledscheme/api/render/TzApiExtension.java:42`; `app/src/main/java/com/vjstb/ledscheme/api/render/TzApiExtension.java:50`; `core/src/main/java/com/vjstb/ledscheme/api/EngineerPreferences.java:22` (+1) | Не проверено |
| `getLibraryStore` | 909 | — | — | Не проверено |
| `getCabinetTypes` | 917 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetConfigPickerDialog.java:74`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:379`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1656` (+7) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:29`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:49`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:51` (+3) | Не проверено |
| `isSharedCabinetType` | 923 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:322`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:339`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:378` (+2) | — | Не проверено |
| `getPaletteCabinetTypes` | 933 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:615`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:965`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:986` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:35` | Не проверено |
| `enableAllInPalette` | 949 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:35` | Не проверено |
| `getKnownCompanies` | 966 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetTypeDialog.java:96`; `app/src/main/java/com/vjstb/ledscheme/ui/EquipmentPresetDialog.java:117` | — | Не проверено |
| `getProjects` | 983 | `app/src/main/java/com/vjstb/ledscheme/ui/CloudProjectsDialog.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:154`; `app/src/main/java/com/vjstb/ledscheme/ui/LocalArchiveDialog.java:82` (+2) | `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:21`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:80`; `app/src/main/java/com/vjstb/ledscheme/api/render/RoomVisualApiExtension.java:80` (+15) | Не проверено |
| `getCurrentProject` | 987 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:134`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:154`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:155` (+32) | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:89`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:56`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectFileOps.java:33` (+7) | Не проверено |
| `getCurrentScene` | 991 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:278`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:287`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:479` (+168) | `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:22`; `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:23`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:89` (+122) | Не проверено |
| `getCurrentScreen` | 995 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:173`; `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:364`; `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:390` (+84) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:109`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:58`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:142` (+2) | Не проверено |
| `getActivePhase` | 999 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:504`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1870`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:2052` (+4) | — | Не проверено |
| `typeOf` | 1003 | `app/src/main/java/com/vjstb/ledscheme/ui/AfterEffectsJsxWriter.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:293`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:368` (+116) | `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:86`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:91`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:99` (+23) | Не проверено |
| `screenOrSurfaceById` | 1018 | `app/src/main/java/com/vjstb/ledscheme/ui/AfterEffectsJsxWriter.java:83`; `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:282`; `app/src/main/java/com/vjstb/ledscheme/ui/PixelGridRenderer.java:398` (+2) | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:184`; `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:265`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:116` (+7) | Не проверено |
| `screensWithSurfaces` | 1036 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:687`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:834`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:860` (+9) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:72`; `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:107`; `core/src/main/java/com/vjstb/ledscheme/api/ops/StageVizOps.java:128` | Не проверено |
| `currentSceneStats` | 1046 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:4023` | — | Не проверено |
| `canUndo` | 1050 | `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:487`; `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerEditorPanel.java:341`; `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerSession.java:107` | `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:84`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:92` | Не проверено |
| `undoDepth` | 1054 | `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:488`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:488` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:63` | Не проверено |
| `selectProject` | 1060 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:134`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:750`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:875` (+1) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectOps.java:148`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectOps.java:166` | Не проверено |
| `selectScene` | 1072 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:139`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:622`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:999` (+3) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectOps.java:168` | Не проверено |
| `setSchemaNodesSizes` | 1088 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2542` | — | Не проверено |
| `selectScreen` | 1100 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:144`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:337`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:349` (+20) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:110`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:122`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:38` (+2) | Не проверено |
| `setActivePhase` | 1107 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:493` | — | Не проверено |
| `addCabinetType` | 1114 | `app/src/main/java/com/vjstb/ledscheme/ui/NewScreenDialog.java:173`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:351` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:50` | Не проверено |
| `updateCabinetType` | 1121 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:342`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:358` | — | Не проверено |
| `moduleFlagRemovalImpact` | 1141 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetTypeDialog.java:347` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:163` | Не проверено |
| `deleteCabinetType` | 1145 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:362` | — | Не проверено |
| `isCabinetTypeInUse` | 1153 | — | — | Не проверено |
| `importCabinetLibrary` | 1175 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:208` | — | Не проверено |
| `exportCabinetLibrary` | 1200 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:199` | — | Не проверено |
| `controllersInScene` | 1229 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:493`; `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctControllerExportDialog.java:73`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1781` (+12) | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:218`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:295`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:76` (+5) | Не проверено |
| `controllersInScene` | 1250 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:493`; `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctControllerExportDialog.java:73`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1781` (+12) | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:218`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:295`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:76` (+5) | Не проверено |
| `addControllerToScreen` | 1264 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:934` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:72` | Не проверено |
| `equipmentPresetById` | 1305 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:75`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:55`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:50` | Не проверено |
| `removeControllerFromScene` | 1338 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1319` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:69` | Не проверено |
| `removeControllerFromScreen` | 1350 | — | — | Не проверено |
| `controllerReplacementOptions` | 1482 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:675` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:34` | Не проверено |
| `replaceController` | 1544 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:753` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:58` | Не проверено |
| `controllerReplacementProblem` | 1551 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:742` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:40` | Не проверено |
| `chainsOnController` | 1563 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:744` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:36` | Не проверено |
| `minimumCardsToKeepWiring` | 1590 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:716` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:41` | Не проверено |
| `replaceController` | 1627 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:753` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:58` | Не проверено |
| `reorderScreens` | 1867 | — | — | Не проверено |
| `reorderControllerInScene` | 1897 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1339` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:78` | Не проверено |
| `controllerForPort` | 1997 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:622`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:828` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:178`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:142` | Не проверено |
| `setControllerBackupLink` | 2036 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1365` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:91` | Не проверено |
| `controllerInstanceLabel` | 2112 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:86` | — | Не проверено |
| `portOffsetOf` | 2124 | `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java:104`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:229`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:626` (+2) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:179`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:87`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:88` (+7) | Не проверено |
| `portOffsetOf` | 2139 | `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java:104`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:229`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:626` (+2) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:179`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:87`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:88` (+7) | Не проверено |
| `isControllerReservedAsBackup` | 2146 | — | — | Не проверено |
| `effectiveSignalPortCount` | 2157 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:134` | — | Не проверено |
| `addProject` | 2171 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1338` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectOps.java:88` | Не проверено |
| `duplicateProject` | 2181 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectOps.java:77` | Не проверено |
| `deleteProject` | 2189 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1329`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1381` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:40` | Не проверено |
| `updateProject` | 2201 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:33` | Не проверено |
| `importProject` | 2213 | `app/src/main/java/com/vjstb/ledscheme/ui/CloudProjectsDialog.java:290`; `app/src/main/java/com/vjstb/ledscheme/ui/ProjectHistoryDialog.java:138` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectFileOps.java:24` | Не проверено |
| `removeProjectForArchive` | 2229 | `app/src/main/java/com/vjstb/ledscheme/ui/LocalArchiveDialog.java:203` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectFileOps.java:36` | Не проверено |
| `restoreProjectFromArchive` | 2245 | `app/src/main/java/com/vjstb/ledscheme/ui/LocalArchiveDialog.java:218` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectFileOps.java:41` | Не проверено |
| `linkProjectToCloud` | 2257 | `app/src/main/java/com/vjstb/ledscheme/ui/CloudProjectsDialog.java:232` | — | Не проверено |
| `updateProjectCloudRevision` | 2265 | `app/src/main/java/com/vjstb/ledscheme/ui/CloudProjectsDialog.java:230` | — | Не проверено |
| `addScene` | 2272 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1317` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:43` | Не проверено |
| `addScene` | 2280 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1317` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:43` | Не проверено |
| `duplicateScene` | 2291 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:49` | Не проверено |
| `updateScene` | 2303 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:56` | Не проверено |
| `deleteScene` | 2318 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1384` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:64` | Не проверено |
| `deleteScene` | 2325 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1384` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ProjectLifecycleOps.java:64` | Не проверено |
| `addScreenAutoPosition` | 2345 | — | — | Не проверено |
| `suggestedNextPosition` | 2353 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1579` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:79` | Не проверено |
| `addScreen` | 2374 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1588` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:83` | Не проверено |
| `addScreen` | 2386 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1588` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:83` | Не проверено |
| `updateScreenGrid` | 2425 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3489` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:142` | Не проверено |
| `updateScreenPosition` | 2438 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:477`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3491` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:113` | Не проверено |
| `updateScreenNotes` | 2450 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3499` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:40` | Не проверено |
| `updateScreenMount` | 2464 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:2566`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3494` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:54`; `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:55`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:42` | Не проверено |
| `updateScreenTruss` | 2484 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:2640` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:53` | Не проверено |
| `updateScreenStructure` | 2525 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3182` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:85` | Не проверено |
| `updateScreenStructure` | 2552 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3182` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:85` | Не проверено |
| `updateScreenStructure` | 2568 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3182` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:85` | Не проверено |
| `updateScreenStructureLive` | 2594 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureSliderController.java:83` | — | Не проверено |
| `setStructureManualLayout` | 2633 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:507` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:33` | Не проверено |
| `setStructureTowerPlacement` | 2662 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:1794`; `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:1807`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:707` | — | Не проверено |
| `setStructureTowerPose` | 2684 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:1679`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:614`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:618` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:66` | Не проверено |
| `addStructureTower` | 2710 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:640` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:41` | Не проверено |
| `removeStructureTower` | 2725 | — | — | Не проверено |
| `removeStructureTowers` | 2739 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:651` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:79` | Не проверено |
| `setStructureScreenPose` | 2759 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:1812`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:589` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:98`; `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:129` | Не проверено |
| `setStructureScreenElevation` | 2780 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:491` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:99` | Не проверено |
| `setStructureScreenElevation` | 2786 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:491` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:99` | Не проверено |
| `addStructureTowerFlush` | 2803 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:636`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:717` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:50` | Не проверено |
| `attachStructureScreen` | 2838 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:790` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:115` | Не проверено |
| `detachStructureScreen` | 2896 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:538` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:119`; `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:128` | Не проверено |
| `setStructureCountTies` | 2906 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:520` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:89` | Не проверено |
| `setStructureTiesPerContact` | 2917 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:513` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:90` | Не проверено |
| `moveStructureTowerToScreen` | 2934 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:528` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:88` | Не проверено |
| `arrangeStructureScreensInLine` | 3001 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:498`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:810` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:128` | Не проверено |
| `setStructureTowerWidth` | 3114 | `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:566` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:69` | Не проверено |
| `toggleStructureCup` | 3132 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:969` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:186` | Не проверено |
| `setStructureCupsEnabled` | 3154 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:1112`; `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java:544` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureOps.java:88` | Не проверено |
| `updateScreenFloor` | 3266 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3330` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:73` | Не проверено |
| `toggleFloorFrameCell` | 3284 | `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlan3DPanel.java:311` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:93` | Не проверено |
| `toggleStructureFrameCell` | 3307 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:686`; `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:732` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:172` | Не проверено |
| `toggleStructureFrameCell` | 3318 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:686`; `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:732` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:172` | Не проверено |
| `toggleStructurePeremychkaCell` | 3343 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:831` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:179` | Не проверено |
| `toggleStructureBaseFrameSection` | 3358 | `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java:903` | `core/src/main/java/com/vjstb/ledscheme/api/ops/StructureManualOps.java:184` | Не проверено |
| `updateScreenSignalSpec` | 3373 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3497` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:41` | Не проверено |
| `autoArrangeScreensInScene` | 3393 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:508` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:196` | Не проверено |
| `currentSceneHasOverlap` | 3417 | — | — | Не проверено |
| `schemaNodesForCurrentScene` | 3459 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:695`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:170`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:180` | — | Не проверено |
| `schemaEdgesForCurrentScene` | 3465 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:699` | — | Не проверено |
| `schemaNodesOfSheet` | 3473 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:769` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:178`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:191`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaReadOps.java:26` (+1) | Не проверено |
| `schemaEdgesOfSheet` | 3488 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:415` | `core/src/main/java/com/vjstb/ledscheme/api/ApiRuntime.java:192`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:183`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:192` (+3) | Не проверено |
| `schemaSheets` | 3515 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:162`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:245`; `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:345` (+5) | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:35`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:110` | Не проверено |
| `schemaSheets` | 3521 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:162`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:245`; `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:345` (+5) | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:35`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:110` | Не проверено |
| `schemaSheetById` | 3530 | — | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:222`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:172`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:197` (+1) | Не проверено |
| `currentSchemaSheet` | 3537 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:127`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:163`; `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:226` (+12) | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:196` | Не проверено |
| `selectSchemaSheet` | 3551 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:127`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:742`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:1001` (+1) | `app/src/main/java/com/vjstb/ledscheme/api/render/VisualApiExtension.java:224`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:197`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:200` | Не проверено |
| `schemaSheetNameProblem` | 3566 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaSheetNameDialog.java:133` | — | Не проверено |
| `suggestSchemaSheetName` | 3584 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:219` | — | Не проверено |
| `addSchemaSheet` | 3600 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:221` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:25` | Не проверено |
| `renameSchemaSheet` | 3616 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:232` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:36` | Не проверено |
| `deleteSchemaSheet` | 3636 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:253` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:44` | Не проверено |
| `duplicateSchemaSheet` | 3662 | `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java:239` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:42` | Не проверено |
| `moveSchemaSheet` | 3707 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:37` | Не проверено |
| `addSchemaNode` | 3769 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:460`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:503` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:66` | Не проверено |
| `moveSchemaNode` | 3808 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:875` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:88` | Не проверено |
| `moveSchemaNodes` | 3825 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1794`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:873` | — | Не проверено |
| `setSchemaNodesPositionLocked` | 3841 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:221` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:86`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:95` | Не проверено |
| `alignSchemaNodes` | 3854 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:231` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:102` | Не проверено |
| `arrangeSchemaNodes` | 3927 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:187` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:104` | Не проверено |
| `resizeSchemaNode` | 3956 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:782` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:89` | Не проверено |
| `schemaNodeFontSizeOverride` | 4024 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2443`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2451`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2558` | — | Не проверено |
| `effectiveNodeFontSize` | 4033 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2498`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2526`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2584` | — | Не проверено |
| `schemaEdgeFontSizeOverride` | 4040 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:991`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:3246` | — | Не проверено |
| `effectiveEdgeFontSize` | 4047 | — | — | Не проверено |
| `setSchemaSheetFontSizes` | 4060 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:401` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:38` | Не проверено |
| `setGroupCollapseDefault` | 4081 | `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:71` | — | Не проверено |
| `autoFitNodeToPorts` | 4085 | — | — | Не проверено |
| `screenNodeFitSize` | 4162 | — | — | Не проверено |
| `screenWiringHeightForWidth` | 4198 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:581` | — | Не проверено |
| `screenWiringWidthForHeight` | 4216 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:582` | — | Не проверено |
| `updateSchemaNode` | 4256 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:435`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:731` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:59`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:87` | Не проверено |
| `setSchemaNodesOrientation` | 4270 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:263` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:90` | Не проверено |
| `rotateSchemaNodes` | 4284 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:488` | — | Не проверено |
| `setOnlyUsedPorts` | 4298 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:278` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:91` | Не проверено |
| `setSchemaNodesUnitsWhenSmall` | 4310 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:294` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:92` | Не проверено |
| `setSchemaNodesFontSize` | 4325 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:578` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:93` | Не проверено |
| `resetPortPlacements` | 4344 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:305` | — | Не проверено |
| `setPortPlacement` | 4389 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:351`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:360`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:857` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:81` | Не проверено |
| `setGroupCollapsed` | 4401 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:399`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:774` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:83`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:158` | Не проверено |
| `setPortRoleOverride` | 4411 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:405` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:84` | Не проверено |
| `setPortThruOverride` | 4421 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:411` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:85` | Не проверено |
| `deleteSchemaNode` | 4430 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:628`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:585` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:99` | Не проверено |
| `deleteSchemaNodes` | 4444 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:624` | — | Не проверено |
| `pasteSchemaNodes` | 4484 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:526` | — | Не проверено |
| `addSchemaEdge` | 4571 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:275`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:315`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:346` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:121` | Не проверено |
| `addSchemaEdge` | 4579 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:275`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:315`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:346` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:121` | Не проверено |
| `addSchemaEdge` | 4588 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:275`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:315`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:346` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:121` | Не проверено |
| `addSchemaEdge` | 4605 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:275`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:315`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:346` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:121` | Не проверено |
| `updateSchemaEdgeLabel` | 4640 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1124` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:142` | Не проверено |
| `setSchemaBusMerged` | 4677 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1155`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1177` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:86` | Не проверено |
| `setSchemaBusLabelOffset` | 4692 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1163`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:832` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:87` | Не проверено |
| `updateSchemaEdgeWire` | 4707 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1127` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:144` | Не проверено |
| `updateSchemaEdgesWireShared` | 4734 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1259` | — | Не проверено |
| `clearSchemaEdgesWireShared` | 4754 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1244` | — | Не проверено |
| `setSchemaEdgesFontSize` | 4772 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1186` | — | Не проверено |
| `setSchemaEdgeWaypoints` | 4786 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:976`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:842`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:864` (+1) | — | Не проверено |
| `setSchemaEdgesWaypoints` | 4794 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:800` | — | Не проверено |
| `setSchemaEdgeDashed` | 4803 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:747` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:146` | Не проверено |
| `setSchemaEdgeColor` | 4810 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:147` | Не проверено |
| `setSchemaEdgesColor` | 4816 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:788`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:798` | — | Не проверено |
| `setSchemaEdgeFontSize` | 4828 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:125`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:757` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:148` | Не проверено |
| `setSchemaEdgeLabelOffset` | 4836 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:765`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:840` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:149` | Не проверено |
| `convertEdgeToManualWithRoute` | 4849 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:823` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:150` | Не проверено |
| `setEdgeRouteMode` | 4861 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:816`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:824`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:832` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:151` | Не проверено |
| `rerouteEdges` | 4873 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:664`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:675` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:158` | Не проверено |
| `deleteSchemaEdge` | 4885 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:636`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:850` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:154` | Не проверено |
| `deleteSchemaEdges` | 4899 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:632` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:121` | Не проверено |
| `clearSchema` | 4911 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:159` | — | Не проверено |
| `addCardToNode` | 4925 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:83` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:25` | Не проверено |
| `removeCardFromNode` | 4934 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:93` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:42` | Не проверено |
| `updateCardOnNode` | 4942 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:88` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:36` | Не проверено |
| `addPowerConnectorToNode` | 4956 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:80` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:48` | Не проверено |
| `addPowerConnectorToNode` | 4963 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:80` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:48` | Не проверено |
| `removePowerConnectorFromNode` | 4975 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:92` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:64` | Не проверено |
| `updatePowerConnectorOnNode` | 4985 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:86` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:57` | Не проверено |
| `setSchemaNodeLoadDeratingPercent` | 5004 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:102` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:94` | Не проверено |
| `getEquipmentPresets` | 5013 | `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctControllerExportDialog.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:460`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaGraphImportDialog.java:134` (+11) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:30`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:131`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:49` (+4) | Не проверено |
| `getEquipmentSeries` | 5022 | `app/src/main/java/com/vjstb/ledscheme/ui/EquipmentPresetDialog.java:245` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:31`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:144` | Не проверено |
| `seriesOf` | 5030 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1581`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1590` | — | Не проверено |
| `cardTemplatesOf` | 5045 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:466`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:471`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:505` (+10) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:135`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:147`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:145` | Не проверено |
| `isSeriesCard` | 5065 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1391`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1419` | — | Не проверено |
| `isSharedEquipmentPreset` | 5097 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:507`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:549`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:596` (+6) | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:52` | Не проверено |
| `presetsForCategory` | 5101 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:433` | — | Не проверено |
| `addEquipmentPreset` | 5111 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:518`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1267` | — | Не проверено |
| `addEquipmentPreset` | 5116 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:518`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1267` | — | Не проверено |
| `addEquipmentPreset` | 5125 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:518`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1267` | — | Не проверено |
| `addEquipmentPresetCopy` | 5153 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:558`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:598`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1316` (+2) | — | Не проверено |
| `saveSchemaNodeAsPreset` | 5177 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:665` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:61` | Не проверено |
| `findPersonalPresetForNode` | 5201 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:647` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:23`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:58` | Не проверено |
| `replaceEquipmentPresetContents` | 5221 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:661` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaLibraryOps.java:56` | Не проверено |
| `updateEquipmentPreset` | 5247 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:535`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:603`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1284` (+2) | — | Не проверено |
| `updateEquipmentPreset` | 5252 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:535`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:603`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1284` (+2) | — | Не проверено |
| `updateEquipmentPreset` | 5257 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:535`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:603`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1284` (+2) | — | Не проверено |
| `savePersonalEquipmentPreset` | 5274 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:74`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:74` | Не проверено |
| `updateInterfaceTypeDefaultRole` | 5294 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:27` | Не проверено |
| `deleteEquipmentPreset` | 5299 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:579`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1297` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:75` | Не проверено |
| `setEquipmentPresetSeries` | 5306 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:520`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:537`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:605` (+4) | — | Не проверено |
| `setControllerPresetFields` | 5320 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:522`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:539`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:607` (+4) | — | Не проверено |
| `addControllerPreset` | 5335 | — | — | Не проверено |
| `getCableTypes` | 5356 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1670` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:32`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:49`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:51` (+2) | Не проверено |
| `isSharedCableType` | 5362 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:670`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:702` | — | Не проверено |
| `cableTypesForMode` | 5366 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:200`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1224`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:454` (+1) | — | Не проверено |
| `cableTypeByLabel` | 5381 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SceneSpecWorkbook.java:114` | — | Не проверено |
| `addCableType` | 5393 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:679`; `app/src/main/java/com/vjstb/ledscheme/ui/WireLabelDialog.java:414` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:77` | Не проверено |
| `addCableType` | 5400 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:679`; `app/src/main/java/com/vjstb/ledscheme/ui/WireLabelDialog.java:414` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:77` | Не проверено |
| `updateCableType` | 5417 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:78` | Не проверено |
| `deleteCableType` | 5428 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:685` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:79` | Не проверено |
| `getPowerConnectorPresets` | 5439 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:197`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1700` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:34`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:81`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:82` | Не проверено |
| `addPowerConnectorPreset` | 5443 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1198` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:81` | Не проверено |
| `renamePowerConnectorPreset` | 5459 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1209` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:81` | Не проверено |
| `deletePowerConnectorPreset` | 5468 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1215` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:82` | Не проверено |
| `importCableLibrary` | 5475 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:210` | — | Не проверено |
| `exportCableLibrary` | 5495 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:201` | — | Не проверено |
| `libraryXlsxVocabulary` | 5504 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:147` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:40`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:46` | Не проверено |
| `importLibraryXlsx` | 5528 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:165` | — | Не проверено |
| `importEquipmentPresetLibrary` | 5543 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:209` | — | Не проверено |
| `exportEquipmentPresetLibrary` | 5564 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:200` | — | Не проверено |
| `getInterfaceTypes` | 5577 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:405`; `app/src/main/java/com/vjstb/ledscheme/ui/InterfaceTypeVersionPicker.java:42`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2501` (+2) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:33`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:25`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:32` | Не проверено |
| `isSharedInterfaceType` | 5595 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:827`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:867`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:880` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:32` | Не проверено |
| `interfaceTypeByName` | 5599 | `app/src/main/java/com/vjstb/ledscheme/ui/InterfaceTypeVersionPicker.java:93`; `app/src/main/java/com/vjstb/ledscheme/ui/InterfaceTypeVersionPicker.java:113`; `app/src/main/java/com/vjstb/ledscheme/ui/InterfaceTypeVersionPicker.java:130` | — | Не проверено |
| `deleteInterfaceType` | 5614 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:834` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:32` | Не проверено |
| `getCableLengthProfiles` | 5628 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:769`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1675` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:35` | Не проверено |
| `isSharedCableLengthProfile` | 5634 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:727`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:768`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:791` | — | Не проверено |
| `cableLengthProfileByName` | 5641 | — | — | Не проверено |
| `cableLengthProfilesForMode` | 5656 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1221`; `app/src/main/java/com/vjstb/ledscheme/ui/WireLabelDialog.java:125` | — | Не проверено |
| `addCableLengthProfile` | 5674 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:735`; `app/src/main/java/com/vjstb/ledscheme/ui/WireLabelDialog.java:434` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:52` | Не проверено |
| `updateCableLengthProfile` | 5681 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:744` | — | Не проверено |
| `deleteCableLengthProfile` | 5690 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:751` | — | Не проверено |
| `getHoistTypes` | 5697 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3758`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:4073` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:36`; `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:125`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenDefaultsOps.java:75` | Не проверено |
| `isSharedHoistType` | 5703 | — | — | Не проверено |
| `addHoistType` | 5715 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:54` | Не проверено |
| `updateHoistType` | 5722 | — | — | Не проверено |
| `deleteHoistType` | 5731 | — | — | Не проверено |
| `getTrussProfiles` | 5738 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3774`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:4091` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:37`; `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:126`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenDefaultsOps.java:76` | Не проверено |
| `isSharedTrussProfile` | 5744 | — | — | Не проверено |
| `addTrussProfile` | 5756 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:56` | Не проверено |
| `updateTrussProfile` | 5763 | — | — | Не проверено |
| `deleteTrussProfile` | 5772 | — | — | Не проверено |
| `getStructureFrameTypes` | 5779 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:2903`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3791`; `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DDialog.java:128` (+1) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:38`; `core/src/main/java/com/vjstb/ledscheme/api/ops/MountOps.java:127`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenDefaultsOps.java:77` | Не проверено |
| `isSharedStructureFrameType` | 5785 | — | — | Не проверено |
| `addStructureFrameType` | 5798 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:58` | Не проверено |
| `updateStructureFrameType` | 5805 | — | — | Не проверено |
| `deleteStructureFrameType` | 5814 | — | — | Не проверено |
| `getCaseTypes` | 5821 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:385`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:389`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:419` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:39`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:88`; `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:112` | Не проверено |
| `isSharedCaseType` | 5827 | — | — | Не проверено |
| `addCaseType` | 5839 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:337`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:440` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:60` | Не проверено |
| `updateCaseType` | 5846 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:339` | — | Не проверено |
| `deleteCaseType` | 5855 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:99` | — | Не проверено |
| `countRoomLayoutReferences` | 5864 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:89` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:38` | Не проверено |
| `getPhysicalOverrides` | 5877 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomDimensionsDialog.java:59`; `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:107`; `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:117` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:38`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:45` | Не проверено |
| `setPhysicalOverride` | 5883 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:45` | Не проверено |
| `getRoomEquipmentTypes` | 5897 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:41`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:88` | Не проверено |
| `isSharedRoomEquipmentType` | 5903 | — | — | Не проверено |
| `addRoomEquipmentType` | 5915 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:284` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:64` | Не проверено |
| `updateRoomEquipmentType` | 5922 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:286` | — | Не проверено |
| `deleteRoomEquipmentType` | 5932 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:97` | — | Не проверено |
| `getRoomFurnitureTypes` | 5940 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:42`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:88` | Не проверено |
| `isSharedRoomFurnitureType` | 5946 | — | — | Не проверено |
| `addRoomFurnitureType` | 5958 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:304` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:66` | Не проверено |
| `updateRoomFurnitureType` | 5965 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java:306` | — | Не проверено |
| `deleteRoomFurnitureType` | 5975 | `app/src/main/java/com/vjstb/ledscheme/ui/RoomLibraryUi.java:98` | — | Не проверено |
| `getReceiverCardTypes` | 5988 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:110`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1061`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1690` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:43`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:49`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:51` | Не проверено |
| `isSharedReceiverCardType` | 5994 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1024`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1060`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1083` | — | Не проверено |
| `addReceiverCardType` | 6006 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1031` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:68` | Не проверено |
| `updateReceiverCardType` | 6013 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1038` | — | Не проверено |
| `deleteReceiverCardType` | 6025 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1043` | — | Не проверено |
| `isReceiverCardTypeReferenced` | 6033 | — | — | Не проверено |
| `getPowerSupplyTypes` | 6066 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:92`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1144`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1695` | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:44`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:49`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:51` | Не проверено |
| `isSharedPowerSupplyType` | 6072 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1107`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1143`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1166` | — | Не проверено |
| `addPowerSupplyType` | 6084 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1114` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:70` | Не проверено |
| `updatePowerSupplyType` | 6091 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1121` | — | Не проверено |
| `deletePowerSupplyType` | 6125 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1126` | — | Не проверено |
| `isPowerSupplyTypeReferenced` | 6133 | — | — | Не проверено |
| `getVehicleTypes` | 6172 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:466`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:545`; `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadVisualizerDialog.java:258` (+2) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:40`; `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:110` | Не проверено |
| `isSharedVehicleType` | 6178 | — | — | Не проверено |
| `addVehicleType` | 6190 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadVisualizerDialog.java:614` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:62` | Не проверено |
| `updateVehicleType` | 6197 | — | — | Не проверено |
| `deleteVehicleType` | 6206 | — | — | Не проверено |
| `getNetworkDeviceTypes` | 6213 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:733`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:584`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:972` (+1) | `core/src/main/java/com/vjstb/ledscheme/api/ops/AgentOps.java:45`; `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:88` | Не проверено |
| `isSharedNetworkDeviceType` | 6219 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:935`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:971`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:994` | — | Не проверено |
| `addNetworkDeviceType` | 6231 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:647`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:942` | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryWriteOps.java:72` | Не проверено |
| `updateNetworkDeviceType` | 6238 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:949` | — | Не проверено |
| `deleteNetworkDeviceType` | 6247 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:954` | — | Не проверено |
| `detectLibraryKind` | 6255 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:95` | — | Не проверено |
| `applyLibrarySyncItems` | 6282 | `app/src/main/java/com/vjstb/ledscheme/ui/LibrarySyncDialog.java:88`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:319` | — | Не проверено |
| `getCustomEquipmentCategories` | 6785 | `app/src/main/java/com/vjstb/ledscheme/ui/EquipmentPresetDialog.java:132` | — | Не проверено |
| `categoryLabel` | 6795 | `app/src/main/java/com/vjstb/ledscheme/ui/ClassicSchemaRenderer.java:605`; `app/src/main/java/com/vjstb/ledscheme/ui/ClassicSchemaRenderer.java:643`; `app/src/main/java/com/vjstb/ledscheme/ui/EquipmentPresetDialog.java:125` (+12) | — | Не проверено |
| `exportAllLibraries` | 6802 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:202` | — | Не проверено |
| `importAllLibraries` | 6823 | `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java:211` | — | Не проверено |
| `equipmentPresetFromLegacyControllerType` | 6890 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/LibraryFileOps.java:67` | Не проверено |
| `isEmpty` | 6919 | `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:187`; `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:189` (+529) | `app/src/main/java/com/vjstb/ledscheme/api/render/NetworkVisualApiExtension.java:22`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:55`; `app/src/main/java/com/vjstb/ledscheme/api/render/RiggingVisualApiExtension.java:82` (+84) | Не проверено |
| `controllerLibraryMigrationPreview` | 6925 | `app/src/main/java/com/vjstb/ledscheme/ui/ControllerLibraryMigrationDialog.java:41` | — | Не проверено |
| `migrateControllerLibraryToEquipmentPresets` | 6968 | `app/src/main/java/com/vjstb/ledscheme/ui/ControllerLibraryMigrationDialog.java:84` | — | Не проверено |
| `addCardToPreset` | 7025 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:112` | — | Не проверено |
| `copyCardsToPreset` | 7036 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1576` | — | Не проверено |
| `removeCardFromPreset` | 7053 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:122`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1428` | — | Не проверено |
| `updateCardOnPreset` | 7061 | `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java:117` | — | Не проверено |
| `setDefaultCardLoadout` | 7076 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java:1455` | — | Не проверено |
| `addPowerConnectorToPreset` | 7081 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:127` | — | Не проверено |
| `addPowerConnectorToPreset` | 7088 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:127` | — | Не проверено |
| `updatePowerConnectorOnPreset` | 7100 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:134` | — | Не проверено |
| `removePowerConnectorFromPreset` | 7116 | `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java:140` | — | Не проверено |
| `addSchemaNodeFromPreset` | 7124 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:493` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:58` | Не проверено |
| `addSchemaNodeFromPresetWithCardOrder` | 7146 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:490` | — | Не проверено |
| `addSchemaNodeFromNetworkDevice` | 7176 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:522` | — | Не проверено |
| `refreshNetworkDevicePorts` | 7196 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:525` | — | Не проверено |
| `canvasesForCurrentScene` | 7270 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:475`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:479` | — | Не проверено |
| `addCanvas` | 7279 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:252` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:66` | Не проверено |
| `updateCanvas` | 7295 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:292` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:83` | Не проверено |
| `deleteCanvas` | 7304 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:302` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:97` | Не проверено |
| `contentLibrary` | 7325 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:315`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:791` | `app/src/main/java/com/vjstb/ledscheme/api/render/Stage3dApiExtension.java:22`; `app/src/main/java/com/vjstb/ledscheme/api/render/TzApiExtension.java:41`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentPreviewOps.java:22` (+1) | Не проверено |
| `contentLayers` | 7330 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:243`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:789`; `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:217` (+3) | — | Не проверено |
| `updatePlacementContentTransform` | 7338 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:186` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:101` | Не проверено |
| `setTimelineDurationSec` | 7351 | `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:124` | — | Не проверено |
| `contentMappings` | 7359 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:668` | — | Не проверено |
| `addContentMapping` | 7364 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:193` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:52` | Не проверено |
| `addDirectMapping` | 7384 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:187` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:52` | Не проверено |
| `addFullFrameMapping` | 7399 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:200` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:52` | Не проверено |
| `duplicateContentMapping` | 7413 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:469` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:57` | Не проверено |
| `updateContentMapping` | 7427 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:245`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:293`; `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:422` (+8) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:55`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:68`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:75` | Не проверено |
| `deleteContentMapping` | 7435 | `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java:481` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:59` | Не проверено |
| `addContentLayer` | 7448 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:389` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:25` | Не проверено |
| `duplicateContentLayer` | 7461 | `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:593` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:34` | Не проверено |
| `updateContentLayer` | 7474 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:340`; `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:413`; `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:510` (+2) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ContentEditOps.java:30` | Не проверено |
| `deleteContentLayer` | 7481 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:108`; `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:597` | — | Не проверено |
| `moveContentLayer` | 7489 | `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java:354`; `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:594`; `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java:595` | — | Не проверено |
| `contentFrame` | 7507 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:386`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java:374`; `app/src/main/java/com/vjstb/ledscheme/ui/StageVizSceneItems.java:19` | — | Не проверено |
| `projectorsForCurrentScene` | 7521 | — | — | Не проверено |
| `addProjector` | 7525 | — | — | Не проверено |
| `deleteProjector` | 7534 | — | — | Не проверено |
| `addScreenToCanvas` | 7542 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:333` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:123`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:191` | Не проверено |
| `movePlacement` | 7555 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java:154`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:550`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java:738` (+3) | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:125`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:193` | Не проверено |
| `removePlacement` | 7562 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:343` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CanvasOps.java:144` | Не проверено |
| `saveVehicleLoadPlan` | 7578 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadVisualizerDialog.java:239` | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:80` | Не проверено |
| `saveNetworkManagerPlan` | 7590 | `app/src/main/java/com/vjstb/ledscheme/ui/NetworkAddressTableDialog.java:245`; `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java:675` | `core/src/main/java/com/vjstb/ledscheme/api/ops/NetworkOps.java:46` | Не проверено |
| `updateScreenDefaults` | 7603 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3676` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenDefaultsOps.java:62` | Не проверено |
| `saveVehicleCaseCounts` | 7615 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:263` | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:31` | Не проверено |
| `saveVehicleCaseCountsProject` | 7625 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:269` | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:31` | Не проверено |
| `saveVehicleCaseCountsCustom` | 7636 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:276` | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:31` | Не проверено |
| `saveVehicleCaseLastScope` | 7648 | `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java:290` | `core/src/main/java/com/vjstb/ledscheme/api/ops/TransportOps.java:32` | Не проверено |
| `updatePlacementMask` | 7665 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:709`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:737`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:738` (+6) | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:89` | Не проверено |
| `setMaskColor` | 7675 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:724` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:46` | Не проверено |
| `setMaskCustomColors` | 7685 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:757` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:45` | Не проверено |
| `setMaskMesh` | 7695 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:729` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:47`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:138` | Не проверено |
| `setMaskHeightMultiplier` | 7702 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:734` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:48`; `core/src/main/java/com/vjstb/ledscheme/api/ops/SurfaceOps.java:136` | Не проверено |
| `setScreenTagColor` | 7710 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3463` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:44` | Не проверено |
| `updateCanvasMaskSettings` | 7750 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java:450` | `core/src/main/java/com/vjstb/ledscheme/api/ops/MaskEditOps.java:64` | Не проверено |
| `deleteScreen` | 7759 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:3510` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:97` | Не проверено |
| `deleteScreens` | 7772 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1415`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1422` | — | Не проверено |
| `of` | 7830 | `app/src/main/java/com/vjstb/ledscheme/ui/AfterEffectsJsxWriter.java:89`; `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:40`; `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java:77` (+204) | `app/src/main/java/com/vjstb/ledscheme/api/render/Stage3dApiExtension.java:18`; `app/src/main/java/com/vjstb/ledscheme/api/render/Stage3dApiExtension.java:23`; `app/src/main/java/com/vjstb/ledscheme/api/render/TransportVisualApiExtension.java:48` (+122) | Не проверено |
| `groupScreens` | 7839 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1275` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:146` | Не проверено |
| `addScreensToGroup` | 7857 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1033` | — | Не проверено |
| `ungroupScreens` | 7865 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1042` | — | Не проверено |
| `dissolveGroups` | 7879 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1015` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:165` | Не проверено |
| `renameGroup` | 7893 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1293` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:156` | Не проверено |
| `setGroupColor` | 7901 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1003` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:157` | Не проверено |
| `setGroupCollapsed` | 7913 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:399`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:774` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaPortOps.java:83`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:158` | Не проверено |
| `duplicateScreens` | 7925 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:890` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:190` | Не проверено |
| `pasteScreens` | 7947 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:915` | — | Не проверено |
| `moveScreens` | 8023 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1544` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:178` | Не проверено |
| `setCabinetsHidden` | 8114 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:419`; `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:595`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:815` | — | Не проверено |
| `setCabinetsType` | 8147 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:613`; `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:617`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1002` | — | Не проверено |
| `moveCabinets` | 8180 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:424` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:113` | Не проверено |
| `addCabinetsAtCells` | 8200 | `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java:588`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:876` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:132` | Не проверено |
| `canAddCabinetNextTo` | 8230 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:900` | — | Не проверено |
| `addCabinetNextTo` | 8247 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:905` | — | Не проверено |
| `toggleCabinetHidden` | 8271 | `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:438`; `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:813` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:91`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenOps.java:184` | Не проверено |
| `assignReceiverCardsManual` | 8335 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:298` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:38` | Не проверено |
| `assignReceiverCardsAuto` | 8341 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:297` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:38` | Не проверено |
| `removeReceiverCard` | 8346 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:321` | — | Не проверено |
| `setReceiverCardPlace` | 8351 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:257` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:56` | Не проверено |
| `setReceiverCardManualOrder` | 8363 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:249`; `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:358` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:75`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:76` | Не проверено |
| `appendReceiverCardManualOrder` | 8371 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:251` | — | Не проверено |
| `resetReceiverCardOrder` | 8379 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:335` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:70` | Не проверено |
| `setModuleNumbering` | 8387 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java:58` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:89` | Не проверено |
| `assignPowerSuppliesManual` | 8398 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:233` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:107` | Не проверено |
| `assignPowerSuppliesAuto` | 8404 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:232` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:107` | Не проверено |
| `assignPowerSuppliesAuto` | 8409 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:232` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:107` | Не проверено |
| `removePowerSupply` | 8415 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:250` | — | Не проверено |
| `setPowerSupplyPlace` | 8420 | `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java:197` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ModuleOps.java:123` | Не проверено |
| `setCabinetTypeOverride` | 8467 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1000` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:83` | Не проверено |
| `setCabinetShapeOverride` | 8500 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:1011` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:85` | Не проверено |
| `setCabinetRotationOverride` | 8515 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:957` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:87` | Не проверено |
| `updateCabinetOffset` | 8534 | `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java:489` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:89` | Не проверено |
| `alignScreenCabinetsToGrid` | 8561 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java:1719` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ScreenEngineeringOps.java:137` | Не проверено |
| `addPowerChain` | 8580 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:128` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:224`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:51` | Не проверено |
| `addSignalChain` | 8749 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:179` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:226`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:56` | Не проверено |
| `setCardBackupLink` | 8877 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:305` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:108` | Не проверено |
| `isCardReservedAsBackup` | 8959 | `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java:134` | — | Не проверено |
| `isCardLevelBackupPort` | 8974 | — | — | Не проверено |
| `deletePowerChain` | 8985 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:558` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:84`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:112` | Не проверено |
| `deleteSignalChain` | 8999 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1212` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:84`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:115` | Не проверено |
| `updatePowerChain` | 9021 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:689` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:52`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:72`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:112` | Не проверено |
| `updateSignalChain` | 9043 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1445` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:57`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:76`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:115` | Не проверено |
| `splitPowerChainLink` | 9094 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:295` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:95` | Не проверено |
| `splitSignalChainLink` | 9123 | `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java:305` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:99` | Не проверено |
| `setSignalBackupPortLink` | 9156 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:263` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ControllerOps.java:123` | Не проверено |
| `signalChainByPort` | 9184 | `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java:173`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:234`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:841` | — | Не проверено |
| `isPortReservedAsBackup` | 9204 | `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java:192`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:169`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:804` (+1) | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:182`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:298`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:145` | Не проверено |
| `isControllerLevelBackupPort` | 9221 | — | — | Не проверено |
| `backupPortLinkCount` | 9229 | — | — | Не проверено |
| `chainEndpointSocketCabinetIds` | 9256 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:2366`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:581` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:215` | Не проверено |
| `autoPopulateSchema` | 9332 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:233`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:410` | `core/src/main/java/com/vjstb/ledscheme/api/ops/SchemaEditOps.java:109` | Не проверено |
| `updateSignalPortCount` | 9779 | — | — | Не проверено |
| `clearChainsOfMode` | 9795 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:443`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1058` | — | Не проверено |
| `isCabinetWiredForSignal` | 9844 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:174`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:541` | — | Не проверено |
| `isCabinetWiredForPower` | 9866 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:124`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:355` | — | Не проверено |
| `powerChainsTouchingScreen` | 9890 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1328`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:113`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:649` (+4) | — | Не проверено |
| `powerChainLoadWatts` | 9910 | — | — | Не проверено |
| `powerChainConnectorAmps` | 9942 | — | — | Не проверено |
| `acknowledgePowerChainOverload` | 9960 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:558` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:123` | Не проверено |
| `setPowerChainColor` | 9967 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:704`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:710` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:73` | Не проверено |
| `setSignalChainColor` | 9974 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1460`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1466` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:77` | Не проверено |
| `overloaded` | 9983 | `app/src/main/java/com/vjstb/ledscheme/ui/ClassicSchemaRenderer.java:596`; `app/src/main/java/com/vjstb/ledscheme/ui/NodeLoadStatsDialog.java:72`; `app/src/main/java/com/vjstb/ledscheme/ui/NodeLoadStatsDialog.java:80` (+5) | `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:75`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:81`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:102` (+2) | Не проверено |
| `blocksExport` | 9987 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:249`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:259` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:149`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:150` | Не проверено |
| `powerChainLoadStatus` | 9995 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:248`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java:551` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:73`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:241`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:251` (+1) | Не проверено |
| `signalChainPixelLoad` | 10008 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:246` | Не проверено |
| `signalChainPortCapacityPixels` | 10043 | — | `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:245`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ChainOps.java:252` | Не проверено |
| `acknowledgeSignalChainOverload` | 10062 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1212` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:124` | Не проверено |
| `overloaded` | 10072 | `app/src/main/java/com/vjstb/ledscheme/ui/ClassicSchemaRenderer.java:596`; `app/src/main/java/com/vjstb/ledscheme/ui/NodeLoadStatsDialog.java:72`; `app/src/main/java/com/vjstb/ledscheme/ui/NodeLoadStatsDialog.java:80` (+5) | `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:75`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:81`; `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:102` (+2) | Не проверено |
| `blocksExport` | 10076 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:249`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:259` | `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:149`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:150` | Не проверено |
| `signalChainLoadStatus` | 10084 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:258`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java:1201` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CalcOps.java:79`; `core/src/main/java/com/vjstb/ledscheme/api/ops/ManualChainOps.java:150` | Не проверено |
| `signalChainsTouchingScreen` | 10095 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java:1337`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:134`; `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java:650` (+4) | — | Не проверено |
| `converterModeLabel` | 10113 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:99` | — | Не проверено |
| `signalPortLegendRows` | 10167 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java:264`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:557` | — | Не проверено |
| `addSignalPortLegendNode` | 10271 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:531` | — | Не проверено |
| `addLineLegendNode` | 10289 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java:540` | — | Не проверено |
| `lineLegendRoles` | 10304 | — | — | Не проверено |
| `lineLegendRoles` | 10323 | — | — | Не проверено |
| `edgeSourceRole` | 10350 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SceneSpecWorkbook.java:154` | — | Не проверено |
| `edgeSourceConnectorType` | 10362 | `app/src/main/java/com/vjstb/ledscheme/ui/stage/SceneSpecWorkbook.java:152` | — | Не проверено |
| `lineLegendPowerNominals` | 10372 | — | — | Не проверено |
| `lineLegendPowerNominals` | 10378 | — | — | Не проверено |
| `networkGraphFromScene` | 10457 | — | — | Не проверено |
| `networkGraphFromSheet` | 10467 | — | — | Не проверено |
| `linkSchemaNodeToController` | 10538 | `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:466`; `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java:478` | — | Не проверено |
| `undo` | 10682 | `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanDialog.java:86`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:132`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:294` (+4) | `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:50`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:36` | Не проверено |
| `undo` | 10693 | `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanDialog.java:86`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:132`; `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:294` (+4) | `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:50`; `core/src/main/java/com/vjstb/ledscheme/api/ops/RoomOps.java:36` | Не проверено |
| `undoLabels` | 10784 | `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java:283` | `core/src/main/java/com/vjstb/ledscheme/api/ops/CoreOps.java:63` | Не проверено |

## Редакторы с дополнительными setter-вызовами

Здесь смешаны редактирование предметной модели и свойства Swing. Это список кандидатов для проверки каждого редактора, а не список готовых API-команд. Swing-оформление исключать после проверки; сохранение проектных параметров через bean setter включать в покрытие.

### `app/src/main/java/com/vjstb/ledscheme/ui/AccountDialog.java`

`setAlignmentX`, `setAuthSession`, `setBorder`, `setDefaultButton`, `setEnabled`, `setForeground`, `setLayout`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/AgentVisuals.java`

`set`, `setClip`, `setCoalesce`, `setColor`, `setDelay`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/ApiSettingsDialog.java`

`setAlignmentX`, `setAutoCreateRowSorter`, `setBorder`, `setContents`, `setEditable`, `setEditor`, `setEnabled`, `setExportDirectory`, `setFileSelectionMode`, `setLayout`, `setMode`, `setPort`, `setRowCount`, `setSelected`, `setSelectedItem`, `setText`, `setToolTipText`, `setValue`, `setVisible`, `settings`

### `app/src/main/java/com/vjstb/ledscheme/ui/AppCommands.java`

`setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/AssembleCardsDialog.java`

`setBorder`, `setCellRenderer`, `setDragEnabled`, `setDropMode`, `setForeground`, `setPreferredSize`, `setResizeWeight`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setTransferHandler`

### `app/src/main/java/com/vjstb/ledscheme/ui/CabinetConfigPickerDialog.java`

`setBorder`, `setCellRenderer`, `setFileFilter`, `setForeground`, `setPreferredSize`, `setSelectedFile`, `setSelectionMode`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/CabinetSelectionEditor.java`

`setAlignmentX`, `setBorder`, `setColor`, `setComponentPopupMenu`, `setContentPane`, `setDefaultCloseOperation`, `setFocusable`, `setFocusableWindowState`, `setLayout`, `setLocation`, `setMaximumSize`, `setMinimumSize`, `setOpaque`, `setPreferredSize`, `setRenderingHint`, `setResizable`, `setStroke`, `setToolTipText`, `setType`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/CabinetTypeDialog.java`

`setAllowedShapes`, `setBorder`, `setColor`, `setCompany`, `setCustomConnectorAmpRating`, `setDefaultButton`, `setDepthMm`, `setEditable`, `setEnabled`, `setExportAsStandardCabinet`, `setHeightMm`, `setItem`, `setLayout`, `setModel`, `setName`, `setPowerConnectorType`, `setPowerConnectorsNeeded`, `setPowerConsumptionW`, `setReceiverCardSeparate`, `setRenderingHint`, `setResolutionHeight`, `setResolutionWidth`, `setRotationDeg`, `setSelected`, `setSelectedItem`, `setShape`, `setSignalConnectorsNeeded`, `setText`, `setVisible`, `setVisibleInPalette`, `setWeightKg`, `setWidthMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/CableLengthProfileDialog.java`

`setAvailableLengthsM`, `setBorder`, `setId`, `setLayout`, `setMarginPercent`, `setMode`, `setName`, `setPreferredSize`, `setSelectedItem`, `setSelectionMode`, `setText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/CableTypeDialog.java`

`setBorder`, `setEditable`, `setForeground`, `setLayout`, `setModel`, `setOnChange`, `setSelectedIndex`, `setSelectedItem`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/CanvasEditorPanel.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`, `setX`, `setY`

### `app/src/main/java/com/vjstb/ledscheme/ui/CanvasPanel.java`

`setColor`, `setFont`, `setNumbering`, `setRenderingHint`, `setStroke`, `setViewPosition`

### `app/src/main/java/com/vjstb/ledscheme/ui/CanvasViewport.java`

`setViewPosition`, `setViewSize`

### `app/src/main/java/com/vjstb/ledscheme/ui/CardBorder.java`

`set`, `setBorder`, `setColor`, `setFont`, `setOpaque`, `setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/CardsConfigDialog.java`

`setAppendToNodeName`, `setBorder`, `setCellRenderer`, `setEnabled`, `setForeground`, `setLayout`, `setPreferredSize`, `setRenderer`, `setRole`, `setSelected`, `setSelectedValue`, `setSelectionMode`, `setText`, `setThru`

### `app/src/main/java/com/vjstb/ledscheme/ui/CaseTypeDialog.java`

`setBorder`, `setCabinetsPerCase`, `setCarriesCabinets`, `setClearanceMm`, `setEnabled`, `setHeightMm`, `setId`, `setLayout`, `setLengthMm`, `setMaxStackCount`, `setName`, `setSelected`, `setText`, `setValue`, `setWeightKg`, `setWidthMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/ChainPatternIcon.java`

`setColor`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/ClassicSchemaRenderer.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/CloudProjectsDialog.java`

`setBorder`, `setCellRenderer`, `setCloudId`, `setCloudRevision`, `setForeground`, `setLayout`, `setPreferredSize`, `setSelectionMode`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/CommandPalette.java`

`setBorder`, `setCellRenderer`, `setContentPane`, `setFixedCellHeight`, `setLocation`, `setPreferredSize`, `setQuickCommands`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setUndecorated`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ContentLayersPanel.java`

`setCanvasId`, `setCellRenderer`, `setDialogTitle`, `setDurationSec`, `setEnabled`, `setFileFilter`, `setFit`, `setForeground`, `setLoop`, `setMappingId`, `setName`, `setOpacity`, `setProjection`, `setRenderer`, `setSelected`, `setSelectedIndex`, `setSelectedItem`, `setSelectionMode`, `setSourcePath`, `setStartSec`, `setText`, `setToolTipText`, `setTrimInSec`, `setValue`, `setVisible`, `setVisibleRowCount`

### `app/src/main/java/com/vjstb/ledscheme/ui/ContextBar.java`

`setEnabled`, `setFocusable`, `setMargin`, `setModel`, `setPopupSize`, `setRenderer`, `setSelectedItem`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ControlRoomPlannerDialog.java`

`set`, `setAutoCreateRowSorter`, `setBackground`, `setBorder`, `setDefaultRenderer`, `setEnabled`, `setForeground`, `setModel`, `setPreferredWidth`, `setPrototypeDisplayValue`, `setRenderer`, `setRowHeight`, `setSelectedItem`, `setSelectionInterval`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ControllerLibraryMigrationDialog.java`

`setBorder`, `setEnabled`, `setFont`, `setForeground`, `setLayout`, `setPreferredSize`

### `app/src/main/java/com/vjstb/ledscheme/ui/CornerPreviewHost.java`

`setLayoutProportion`, `setToolTipText`, `setViewOnly`

### `app/src/main/java/com/vjstb/ledscheme/ui/DesksTopBar.java`

`setFocusable`, `setFont`, `setForeground`, `setHorizontalAlignment`, `setOpaque`, `setPreferredSize`, `setText`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/EquipmentPresetDialog.java`

`setBorder`, `setColumns`, `setDefaultButton`, `setEditable`, `setForeground`, `setItem`, `setLayout`, `setModel`, `setRenderer`, `setSelected`, `setSelectedItem`, `setText`, `setToolTipText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ExportProgressDialog.java`

`setBorder`, `setContentPane`, `setCursor`, `setDefaultCloseOperation`, `setEnabled`, `setLocationRelativeTo`, `setMaximum`, `setPreferredSize`, `setString`, `setStringPainted`, `setText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ExportSettingsDialog.java`

`setBorder`, `setDefaultButton`, `setDocExportOptions`, `setEditable`, `setEnabled`, `setExportSchemaStyle`, `setForeground`, `setSelectedItem`, `setText`, `setToolTipText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlan3DPanel.java`

`setDepthBits`, `setForeground`

### `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanDialog.java`

`setBorder`

### `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanPanel.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/FloorPlanViewPanel.java`

`setAlignmentX`, `setBorder`, `setFloorPlanViewMode`, `setForeground`, `setLayout`, `setSelected`, `setShowCabinets`, `setStatusListener`, `setText`, `setToolTipText`, `setViewAngle`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/GuideDialog.java`

`setBorder`, `setCaretPosition`, `setContentType`, `setDividerLocation`, `setEditable`, `setPreferredSize`, `setResizeWeight`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setUnitIncrement`

### `app/src/main/java/com/vjstb/ledscheme/ui/GuideShell.java`

`setAlignmentX`, `setBorder`, `setColor`, `setEnabled`, `setFocusable`, `setFont`, `setForeground`, `setFraction`, `setHorizontalTextPosition`, `setIcon`, `setIconTextGap`, `setLayout`, `setOpaque`, `setPreferredSize`, `setRenderingHint`, `setStroke`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/HotkeysDialog.java`

`setAlignmentX`, `setBinding`, `setBorder`, `setContentPane`, `setFocusable`, `setForeground`, `setHorizontalAlignment`, `setLayout`, `setLocationRelativeTo`, `setMaximumSize`, `setPreferredSize`, `setSize`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/InterfaceTypeVersionPicker.java`

`setSelectedIndex`, `setSelectedItem`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/LabelEditDialog.java`

`setBorder`, `setDefaultButton`, `setLocation`, `setLocationRelativeTo`, `setSelected`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/LctPresetMasterDialog.java`

`set`, `setBackground`, `setBorder`, `setCellRenderer`, `setColor`, `setCols`, `setDefaultButton`, `setEnabled`, `setFont`, `setForeground`, `setLayout`, `setOnChanged`, `setOnEmptyCellClicked`, `setPreferredSize`, `setRenderingHint`, `setRows`, `setSelectionMode`, `setStroke`, `setText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/LibraryExportImportPanel.java`

`setCaretPosition`, `setEditable`, `setFileFilter`, `setLineWrap`, `setPreferredSize`, `setSelectedFile`, `setSelectedItem`, `setToolTipText`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/LibrarySyncDialog.java`

`setAlignmentX`, `setBorder`, `setIndeterminate`, `setLayout`, `setText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ListSizing.java`

`setMaximumSize`, `setMinimumSize`, `setPreferredSize`

### `app/src/main/java/com/vjstb/ledscheme/ui/LoadBadge.java`

`setColor`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/LocalArchiveDialog.java`

`setArchiveFolder`, `setBorder`, `setCellRenderer`, `setCurrentDirectory`, `setDialogTitle`, `setFileSelectionMode`, `setForeground`, `setLayout`, `setPreferredSize`, `setSelectionMode`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/MainFrame.java`

`setBorder`, `setBusy`, `setEnabled`, `setFocusable`, `setForeground`, `setMaximumSize`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/MainMenuBar.java`

`setControllerLibraryMigrated`, `setEnabled`, `setLafStyle`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java`

`setBorder`, `setCellRenderer`, `setColor`, `setContinuousLayout`, `setEnabled`, `setFillsViewportHeight`, `setFlipX`, `setFlipY`, `setFont`, `setForeground`, `setH`, `setHeightPx`, `setModel`, `setName`, `setPreferredSize`, `setRects`, `setReferenceId`, `setRenderer`, `setRenderingHint`, `setResizeWeight`, `setRotation`, `setRowHeight`, `setRowSelectionInterval`, `setScreenId`, `setSelected`, `setSelectedIndex`, `setSelectedItem`, `setSelectionMode`, `setState`, `setStroke`, `setText`, `setToolTipText`, `setValue`, `setW`, `setWidthPx`, `setX`, `setY`

### `app/src/main/java/com/vjstb/ledscheme/ui/MaskCustomColorsDialog.java`

`setBackground`, `setBorder`, `setColor`, `setContentPane`, `setDefaultButton`, `setForeground`, `setLocationRelativeTo`, `setOpaque`, `setPreferredSize`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/MaskExportSet.java`

`setCaretPosition`, `setEditable`

### `app/src/main/java/com/vjstb/ledscheme/ui/MaskImage.java`

`setClip`

### `app/src/main/java/com/vjstb/ledscheme/ui/MaskPreviewViewer.java`

`setBorder`, `setColor`, `setContentPane`, `setDefaultCloseOperation`, `setForeground`, `setLocationRelativeTo`, `setPreferredSize`, `setRenderingHint`, `setRepeats`, `setSelectedItem`, `setText`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/MathFields.java`

`setAllowsInvalid`, `setBorder`, `setCommitsOnValidEdit`, `setFormatterFactory`, `setHorizontalAlignment`, `setMaximum`, `setMinimum`, `setText`, `setValueClass`

### `app/src/main/java/com/vjstb/ledscheme/ui/ModerationDialog.java`

`setAlignmentX`, `setBorder`, `setCellRenderer`, `setEnabled`, `setForeground`, `setLayout`, `setPreferredSize`, `setSelectionMode`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ModulesDialog.java`

`setAlignmentX`, `setBorder`, `setColumns`, `setDaemon`, `setDialogTitle`, `setEnabled`, `setFileSelectionMode`, `setLayout`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/NamedRenderer.java`

`setSize`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkAddressTableDialog.java`

`setAutoResizeMode`, `setBorder`, `setDefaultRenderer`, `setIpAddress`, `setRowHeight`, `setRows`, `setText`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkAttachmentDialog.java`

`setBorder`, `setGateway`, `setIpAddress`, `setLayout`, `setPorts`, `setSubnetMask`, `setText`, `setToolTipText`, `setWebInterfaceUrl`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkCanvasPanel.java`

`setAdminLaptop`, `setColor`, `setCustomLabel`, `setDeviceTypeId`, `setEnabled`, `setEthernetPortCount`, `setFont`, `setFromDeviceId`, `setFromPort`, `setHeight`, `setIpAddress`, `setLinkedSchemaNodeId`, `setRenderingHint`, `setStroke`, `setToDeviceId`, `setToPort`, `setToolTipText`, `setValue`, `setVisible`, `setWidth`, `setX`, `setXMm`, `setY`, `setYMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkDeviceParamsDialog.java`

`setBorder`, `setEnabled`, `setEthernetPortCount`, `setHasWebInterface`, `setLayout`, `setNote`, `setOpticalPortCount`, `setSelected`, `setText`, `setToolTipText`, `setValue`, `setWebInterfaceUrl`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkDeviceTypeDialog.java`

`setBorder`, `setCategory`, `setCompany`, `setDescription`, `setEthernetPortCount`, `setId`, `setLayout`, `setName`, `setOpticalPortCount`, `setSelectedItem`, `setText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java`

`setAvailability`, `setBackground`, `setBorder`, `setCellRenderer`, `setColor`, `setDragEnabled`, `setForeground`, `setIcon`, `setIconTextGap`, `setInitialDelay`, `setLayout`, `setName`, `setOnChanged`, `setOpaque`, `setPlan`, `setPreferredSize`, `setResizeWeight`, `setSelectedIndex`, `setSelectedValue`, `setSelectionMode`, `setText`, `setToolTipText`, `setTransferHandler`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkPingDialog.java`

`setBorder`, `setEditable`, `setEnabled`, `setFont`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/NetworkScanDialog.java`

`setBorder`, `setDefaultRenderer`, `setEnabled`, `setLayout`, `setRowHeight`, `setSelectionMode`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/NewScreenDialog.java`

`setBorder`, `setDefaultButton`, `setLayout`, `setRenderer`, `setSelectedIndex`, `setSelectedItem`, `setText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/NodeLoadStatsDialog.java`

`setBackground`, `setBorder`, `setCaretPosition`, `setDefaultButton`, `setEditable`, `setEditorKit`, `setLayout`, `setLocationRelativeTo`, `setPreferredSize`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctControllerExportDialog.java`

`setEnabled`, `setFileFilter`, `setRenderer`, `setSelectedFile`

### `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctImportDialog.java`

`setEditable`, `setFileFilter`, `setFont`, `setPreferredSize`

### `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctScreenKindDialog.java`

`setBorder`, `setDefaultButton`, `setEnabled`, `setForeground`, `setLayout`, `setPreferredSize`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/NovaLctScreenOrderDialog.java`

`setBorder`, `setCellRenderer`, `setDefaultButton`, `setEnabled`, `setForeground`, `setLayout`, `setPreferredSize`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setVisible`, `setVisibleRowCount`

### `app/src/main/java/com/vjstb/ledscheme/ui/OnboardingDialog.java`

`setAlignmentX`, `setBorder`, `setEnabled`, `setLayout`, `setLookAndFeel`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/PersonalizationDialog.java`

`set`, `setActiveProfile`, `setAlignmentX`, `setBackground`, `setBorder`, `setCabinetPaletteViewMode`, `setFontFamily`, `setLafStyle`, `setLayout`, `setMaximumSize`, `setModel`, `setOpticalLineStyle`, `setPreferencesMatrixView`, `setPreferredFontFamily`, `setPreferredSize`, `setReceiverCardColor`, `setRenderer`, `setSchemaRenderMode`, `setSchemaRoleLineColor`, `setSchemaStylePreset`, `setSelectedIndex`, `setSelectedItem`, `setSignalSideScrollUnitPx`, `setToolTipText`, `setUiScalePercent`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/PixelGridRenderer.java`

`setColor`, `setComposite`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/PortPickerPanel.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setCursor`, `setEnabled`, `setFocusable`, `setFont`, `setForeground`, `setMargin`, `setOpaque`, `setPreferredSize`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/PowerConnectorsConfigDialog.java`

`setBorder`, `setCellRenderer`, `setEditable`, `setEnabled`, `setForeground`, `setItem`, `setLayout`, `setLoadDeratingPercent`, `setModel`, `setPreferredSize`, `setRenderer`, `setSelectedItem`, `setSelectionMode`, `setText`, `setThru`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/PowerSupplyTypeDialog.java`

`setBorder`, `setCableLengthMm`, `setCardOutput`, `setCompany`, `setId`, `setInputVoltage`, `setLayout`, `setLineWrap`, `setName`, `setNotes`, `setOutputs`, `setPhysical`, `setRatedPowerW`, `setSelected`, `setText`, `setVendor`, `setWeightKg`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/PreferencesDialog.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setCurrentDirectory`, `setDialogTitle`, `setEditable`, `setEnabled`, `setExportRootFolder`, `setFileFilter`, `setFileSelectionMode`, `setFont`, `setForeground`, `setLayout`, `setMaskLogoImagePath`, `setMinimumSize`, `setModuleNumberFormat`, `setOpaque`, `setPowerSocketWiringEnabled`, `setPreferredSize`, `setReceiverCardNumbering`, `setRenderer`, `setSchemaLabelPaddingPx`, `setSchemaRouteStubPx`, `setSchemaScreenEntrySide`, `setSchemaWireHopStyle`, `setSelected`, `setSelectedFile`, `setSelectedItem`, `setSignalSocketWiringEnabled`, `setSnapStrengthPercent`, `setSnapThresholdPx`, `setSyncServerUrlOverride`, `setText`, `setToolTipText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/ProgressRing.java`

`setColor`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/ProjectHistoryDialog.java`

`setBorder`, `setCellRenderer`, `setCloudId`, `setCloudRevision`, `setForeground`, `setPreferredSize`, `setSelectionMode`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/ProposeDialog.java`

`setAlignmentX`, `setBorder`, `setEnabled`, `setForeground`, `setLayout`, `setLineWrap`, `setText`, `setVisible`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/QuickPanel.java`

`setFocusable`, `setQuickCommands`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/RadialMenu.java`

`setAlwaysOnTop`, `setBackground`, `setCenterHover`, `setColor`, `setContentPane`, `setFocusableWindowState`, `setFont`, `setHover`, `setLocation`, `setRenderingHint`, `setSize`, `setStroke`, `setType`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ReceiverCardTypeDialog.java`

`setBorder`, `setCompany`, `setId`, `setLayout`, `setLineWrap`, `setMaxHeightPx`, `setMaxPixels`, `setMaxWidthPx`, `setModuleOutputs`, `setName`, `setNotes`, `setPhysical`, `setPowerW`, `setRibbonLengthMm`, `setText`, `setVendor`, `setWeightKg`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/RecentColorsChooserPanel.java`

`setBackground`, `setBorder`, `setBorderPainted`, `setLayout`, `setOpaque`, `setPreferredSize`, `setSelectedColor`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/RiggingSchemaImageWriter.java`

`setColor`, `setFont`, `setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/RoomDimensionsDialog.java`

`setBorder`, `setDefaultButton`, `setEnabled`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/RoomDimensionsPanel.java`

`setDepthMm`, `setEnabled`, `setFormFactor`, `setHeightMm`, `setParts`, `setPowerW`, `setRackUnits`, `setSelectedIndex`, `setText`, `setToolTipText`, `setWeightKg`, `setWidthMm`, `setWidthTwelfths`

### `app/src/main/java/com/vjstb/ledscheme/ui/RoomItemDialog.java`

`setBorder`, `setCategory`, `setCompany`, `setDefaultButton`, `setDepthMm`, `setDiagonalIn`, `setEditable`, `setFormFactor`, `setHeightMm`, `setKind`, `setLengthMm`, `setName`, `setParts`, `setPhysical`, `setPowerW`, `setRackUnits`, `setRole`, `setSelectedItem`, `setText`, `setToolTipText`, `setVisible`, `setWeightKg`, `setWidthMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/RoomPartsDialog.java`

`set`, `setBorder`, `setColor`, `setDefaultButton`, `setDepthMm`, `setEditor`, `setEnabled`, `setHeightMm`, `setName`, `setPreferredSize`, `setRenderingHint`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setToolTipText`, `setValue`, `setVisible`, `setWeightKg`, `setWidthMm`, `setXMm`, `setYMm`, `setZMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/RoundedPanel.java`

`setColor`, `setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/ScenarioListDialog.java`

`setBorder`, `setCellRenderer`, `setPreferredSize`, `setSelectedIndex`, `setSelectionMode`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ScenarioPlayerDialog.java`

`setBorder`, `setColor`, `setComposite`, `setEnabled`, `setFont`, `setForeground`, `setOnHotspotClicked`, `setPreferredSize`, `setRenderingHint`, `setStep`, `setStroke`, `setText`, `setToolTipText`, `setVerticalAlignment`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/SceneCanvasPanel.java`

`setColor`, `setComposite`, `setFont`, `setNumbering`, `setOffsetXMm`, `setOffsetYMm`, `setPosXMm`, `setPosYMm`, `setRenderingHint`, `setScale`, `setStroke`, `setViewPosition`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java`

`setBorder`, `setColor`, `setEditable`, `setEnabled`, `setFont`, `setItem`, `setRenderingHint`, `setScale`, `setStroke`, `setToolTipText`, `setVisible`, `setX`, `setY`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaContextMenus.java`

`setBackground`, `setEnabled`, `setOpaque`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaExporter.java`

`setColor`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaGraphImportDialog.java`

`setBorder`, `setDefaultButton`, `setDialogTitle`, `setEditable`, `setFileFilter`, `setFont`, `setLineWrap`, `setPreferredSize`, `setSelectedIndex`, `setSelectedItem`, `setText`, `setToolTipText`, `setUnitIncrement`, `setVisible`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaImportDialog.java`

`setBorder`, `setEnabled`, `setFont`, `setForeground`, `setLayout`, `setSelected`, `setSelectedItem`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaInteractionController.java`

`setCursor`, `setHeight`, `setLabelDx`, `setLabelDy`, `setValue`, `setViewPosition`, `setWaypoints`, `setWidth`, `setX`, `setY`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaNodeContent.java`

`setBackground`, `setBorder`, `setColor`, `setEnabled`, `setFont`, `setLocationRelativeTo`, `setPreferredSize`, `setRenderingHint`, `setSchemaCableLineColor`, `setSize`, `setStroke`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaPanel.java`

`setAlignmentX`, `setBorder`, `setContinuousLayout`, `setEnabled`, `setForeground`, `setInteraction`, `setMaximumSize`, `setMinimumSize`, `setModel`, `setOnChanged`, `setOnScreenActivated`, `setRenderer`, `setResizeWeight`, `setSelected`, `setSelectedIndex`, `setSelectedItem`, `setText`, `setToolTipText`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaRouting.java`

`set`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemaSheetNameDialog.java`

`setBorder`, `setDefaultButton`, `setEnabled`, `setForeground`, `setLayout`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemeImageWriter.java`

`setAttribute`, `setColor`, `setCompressionMode`, `setCompressionQuality`, `setCompressionType`, `setOutput`, `setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/SchemeRenderer.java`

`setAttribute`, `setColor`, `setCompressionMode`, `setCompressionQuality`, `setFont`, `setOutput`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/SegmentedControl.java`

`setBorderPainted`, `setColor`, `setContentAreaFilled`, `setFocusable`, `setMargin`, `setOpaque`, `setRenderingHint`, `setRolloverEnabled`, `setSelected`

### `app/src/main/java/com/vjstb/ledscheme/ui/SettingsDialog.java`

`setAlignmentX`, `setBorder`, `setCellRenderer`, `setColumns`, `setFixedCellHeight`, `setFont`, `setForeground`, `setHorizontalScrollBarPolicy`, `setLayout`, `setMaximumSize`, `setModel`, `setOpaque`, `setPreferredSize`, `setSelected`, `setSelectedItem`, `setSelectedValue`, `setSelectionMode`, `setText`, `setUiShell`, `setUnitIncrement`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/ShellIcons.java`

`setColorFilter`

### `app/src/main/java/com/vjstb/ledscheme/ui/ShellTheme.java`

`setGlobalExtraDefaults`, `setPreferredFontFamily`, `setPreferredMonospacedFontFamily`

### `app/src/main/java/com/vjstb/ledscheme/ui/SpinnerWheel.java`

`setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/StageSwitcher.java`

`setFocusPainted`, `setPreferredSize`, `setSelected`

### `app/src/main/java/com/vjstb/ledscheme/ui/StageViz3DPanel.java`

`setCoalesce`, `setColor`, `setDepthBits`, `setFBO`, `setFocusable`, `setFovDeg`, `setNumSamples`, `setOnscreen`, `setPitchDeg`, `setRenderingHint`, `setRepeats`, `setSampleBuffers`, `setTexParameterf`, `setTexParameteri`, `setXMm`, `setYMm`, `setYawDeg`, `setZMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/StageVizTextures.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DControlsPanel.java`

`setAlignmentX`, `setBorder`, `setEnabled`, `setFocusable`, `setForeground`, `setLayout`, `setMaximum`, `setMaximumSize`, `setMinimum`, `setName`, `setPreferredSize`, `setRepeats`, `setSelectedItem`, `setText`, `setToolTipText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DDialog.java`

`setActiveNewCellFrameTypeId`, `setBorder`, `setContinuousLayout`, `setDividerLocation`, `setDividerSize`, `setLayout`, `setMinimumSize`, `setModel`, `setRenderer`, `setResizeWeight`, `setViewAngle`

### `app/src/main/java/com/vjstb/ledscheme/ui/Structure3DPanel.java`

`setDepthBits`, `setFocusable`, `setForeground`, `setupOf`

### `app/src/main/java/com/vjstb/ledscheme/ui/StructureLayoutPanel.java`

`setAlignmentX`, `setAvailableWidth`, `setBorder`, `setCellRenderer`, `setEditor`, `setEnabled`, `setFocusable`, `setFont`, `setForeground`, `setLayout`, `setLayoutMode`, `setMaximumSize`, `setName`, `setPreferredSize`, `setRaw`, `setRenderer`, `setSelected`, `setSelectedIndex`, `setSelectedIndices`, `setSelectedItem`, `setSelectedValue`, `setSelectionListener`, `setSelectionMode`, `setText`, `setToolTipText`, `setUnitIncrement`, `setValue`, `setVisible`, `setVisibleRowCount`

### `app/src/main/java/com/vjstb/ledscheme/ui/StructureSliderController.java`

`setStructureTowerHeightMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/SyncButton.java`

`setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/TimelinePanel.java`

`setBorder`, `setColor`, `setDefaultCloseOperation`, `setDurationSec`, `setFocusPainted`, `setFont`, `setHorizontalAlignment`, `setLocationRelativeTo`, `setMinimumSize`, `setPreferredSize`, `setRenderingHint`, `setSize`, `setStartSec`, `setStroke`, `setText`, `setToolTipText`, `setTrimInSec`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/TzEditorDialog.java`

`set`, `setAccentColor`, `setBackground`, `setBorder`, `setBullets`, `setCellRenderer`, `setColumns`, `setContinuousLayout`, `setCurrentDirectory`, `setEditable`, `setEnabled`, `setFileFilter`, `setFixedCellHeight`, `setFontName`, `setForeground`, `setId`, `setImage`, `setImageAutoLayout`, `setImagePath`, `setImageWidthPercent`, `setItem`, `setLevel`, `setLineWrap`, `setLogoPath`, `setName`, `setNotes`, `setOpaque`, `setPreferredSize`, `setPreviewCamera`, `setPreviewContent`, `setPreviewTimeSec`, `setPreviewWidthPx`, `setRenderer`, `setRepeats`, `setResizeWeight`, `setRowCount`, `setRowHeight`, `setSelected`, `setSelectedFile`, `setSelectedIndex`, `setSelectedItem`, `setSelectionMode`, `setSource`, `setText`, `setTitle`, `setToolTipText`, `setType`, `setValue`, `setVariables`, `setViewPosition`, `setVisible`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/UiKit.java`

`setAlignmentX`, `setBorder`, `setChooserPanels`, `setDividerLocation`, `setDragEnabled`, `setDropMode`, `setForeground`, `setLayout`, `setLayoutProportion`, `setMaximumSize`, `setPreferredSize`, `setText`, `setTransferHandler`, `setUnitIncrement`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/UiShells.java`

`setCompletion`, `setCurrent`, `setVisible`, `setWorkspaceDesks`, `settings`

### `app/src/main/java/com/vjstb/ledscheme/ui/UnitOverlayPainter.java`

`setColor`, `setFont`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/UpdateDialog.java`

`setAlignmentX`, `setBorder`, `setEnabled`, `setForeground`, `setIndeterminate`, `setLayout`, `setText`, `setValue`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/UpdateNoticeDialog.java`

`setAlignmentX`, `setBorder`, `setDefaultButton`, `setDismissedUpdateVersion`, `setForeground`, `setLayout`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/VehicleCalculatorDialog.java`

`setBackground`, `setBorder`, `setCellEditor`, `setCellRenderer`, `setForeground`, `setLayout`, `setOpaque`, `setRenderer`, `setRowHeight`, `setSelectedIndex`, `setSelectedIndices`, `setSelectedItem`, `setSelectionMode`, `setSnapEnabled`, `setText`, `setToolTipText`, `setVerticalAlignment`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadCanvasPanel.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadSchemaImageWriter.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/VehicleLoadVisualizerDialog.java`

`setBackground`, `setBorder`, `setCaseTypeId`, `setCellRenderer`, `setColor`, `setDragEnabled`, `setEnabled`, `setFont`, `setForeground`, `setIcon`, `setLayout`, `setListData`, `setNote`, `setOnChanged`, `setOpaque`, `setPlacements`, `setPreferredSize`, `setRenderer`, `setResizeWeight`, `setRotated`, `setSections`, `setSelectedIndex`, `setSelectedItem`, `setSelectionMode`, `setSnapEnabled`, `setStackCount`, `setText`, `setToolTipText`, `setTransferHandler`, `setUnitIncrement`, `setVehicle`, `setVehicleTypeId`, `setVertical`, `setVisible`, `setXMm`, `setYMm`, `setZoom`

### `app/src/main/java/com/vjstb/ledscheme/ui/VehicleTypeDialog.java`

`setBorder`, `setCargoHeightMm`, `setCargoLengthMm`, `setCargoWidthMm`, `setId`, `setLayout`, `setName`, `setPayloadKg`, `setText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/VideoTimingCalculatorDialog.java`

`setAlignmentX`, `setAutoResizeMode`, `setBorder`, `setCellRenderer`, `setColumns`, `setContents`, `setFont`, `setLayout`, `setMaximumSize`, `setPreferredSize`, `setPreferredWidth`, `setRowHeight`, `setSelectedItem`, `setText`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/WireLabelDialog.java`

`setBorder`, `setDefaultButton`, `setEditable`, `setEnabled`, `setForeground`, `setItem`, `setLayout`, `setModel`, `setSelectedItem`, `setText`, `setToolTipText`, `setValue`

### `app/src/main/java/com/vjstb/ledscheme/ui/WorkspaceShell.java`

`set`, `setBorder`, `setColor`, `setComponentPopupMenu`, `setContentAreaFilled`, `setContinuousLayout`, `setDividerSize`, `setEnabled`, `setFocusable`, `setFocused`, `setHorizontalTextPosition`, `setIconTextGap`, `setMinimumSize`, `setOpaque`, `setPreferredSize`, `setRenderingHint`, `setResizeWeight`, `setScreenOverride`, `setSelectedItem`, `setStroke`, `setToolTipText`, `setVerticalTextPosition`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/AssignParts.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setFont`, `setForeground`, `setOpaque`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/CardAssignPanel.java`

`setAlignmentX`, `setBorder`, `setCellRenderer`, `setDefaultRenderer`, `setFillsViewportHeight`, `setForeground`, `setOpaque`, `setPreferredSize`, `setPreferredWidth`, `setReorderingAllowed`, `setRowHeight`, `setRowSelectionInterval`, `setSelected`, `setSelectedIndex`, `setSelectionMode`, `setShowGrid`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ConnectionMapExport.java`

`setColor`, `setFont`, `setRenderingHint`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ModularEditorView.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setContinuousLayout`, `setForeground`, `setLayout`, `setMinimumSize`, `setPreferredSize`, `setResizeWeight`, `setText`, `setUnitIncrement`, `setViewportView`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ModuleDraw.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ModuleGridCanvas.java`

`setColor`, `setValue`, `setViewPosition`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/NumberingPalette.java`

`setColor`, `setFont`, `setForeground`, `setOpaque`, `setSelected`, `setStroke`, `setText`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerAssignPanel.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setCellRenderer`, `setColor`, `setFont`, `setForeground`, `setOpaque`, `setPreferredSize`, `setSelected`, `setSelectedIndex`, `setSelectionMode`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesCanvas.java`

`setColor`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/PowerSuppliesView.java`

`setActiveSupplyId`, `setAutoInfo`, `setData`, `setEnabled`, `setListener`, `setSelected`, `setShowCables`, `setSupplies`, `setText`, `setToolTipText`, `setTypes`, `setWarnings`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsCanvas.java`

`setColor`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverCardsView.java`

`setActiveCardId`, `setCards`, `setData`, `setEnabled`, `setListener`, `setPattern`, `setPreviewProvider`, `setSelected`, `setShowRibbons`, `setText`, `setToolTipText`, `setTypes`, `setWarnings`

### `app/src/main/java/com/vjstb/ledscheme/ui/receiver/ReceiverWarningsBar.java`

`setBorder`, `setBorderPainted`, `setCellRenderer`, `setContentAreaFilled`, `setFocusable`, `setFont`, `setForeground`, `setPreferredSize`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/ControlRoomExporter.java`

`setColor`, `setFont`, `setRenderingHint`, `setSize`, `setTopView`, `setUnits`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/EdtStallWatchdog.java`

`setDaemon`, `setPriority`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/ElevationView.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/InspectorBar.java`

`setEnabled`, `setFont`, `setForeground`, `setKind`, `setLay`, `setLayout`, `setLooseMode`, `setName`, `setOnTop`, `setRenderer`, `setSelectedIndex`, `setSelectedItem`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/LibraryPalette.java`

`setAlignmentX`, `setBorder`, `setCellRenderer`, `setColor`, `setEnabled`, `setFocusable`, `setFont`, `setLayout`, `setLength`, `setMargin`, `setRenderingHint`, `setSelected`, `setSelectedIndex`, `setSelectionMode`, `setStroke`, `setText`, `setToolTipText`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/PlanPanel.java`

`setMode`, `setRunId`, `setSCm`, `setXCm`, `setYCm`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/PlanView.java`

`setColor`, `setFont`, `setRenderingHint`, `setStroke`, `setTransform`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/PlannerEditorPanel.java`

`setBorder`, `setBorderPainted`, `setColor`, `setContentAreaFilled`, `setContinuousLayout`, `setDividerLocation`, `setDividerSize`, `setDrawKind`, `setEnabled`, `setFocusable`, `setFont`, `setForeground`, `setIcon`, `setLayout`, `setMode`, `setPreferredSize`, `setRepeats`, `setResizeWeight`, `setRoomDepthCm`, `setRoomWidthCm`, `setSelected`, `setSelectedItem`, `setText`, `setToolTipText`, `setTopView`, `setUnits`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RacksPanel.java`

`setClip`, `setColor`, `setEnabled`, `setFont`, `setRenderingHint`, `setStack`, `setStroke`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RoomDnd.java`

`setColor`, `setFeedback`, `setFont`, `setGlassPane`, `setRenderingHint`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RoomOverridesDialog.java`

`setBorder`, `setDefaultButton`, `setDepthCm`, `setHeightCm`, `setName`, `setOverrides`, `setPowerW`, `setText`, `setVisible`, `setWeightKg`, `setWidthCm`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RoomPartsPainter.java`

`setColor`, `setStroke`, `setTransform`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RoomText.java`

`setBorder`, `setEditable`, `setFocusable`, `setFont`, `setForeground`, `setLineWrap`, `setOpaque`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/RoomTheme.java`

`set`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/SpecPanel.java`

`setCaretPosition`, `setContentType`, `setContents`, `setEditable`, `setEditorKit`, `setStyleSheet`, `setText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/room/WarningsBar.java`

`setBorder`, `setBorderPainted`, `setCellRenderer`, `setContentAreaFilled`, `setFocusable`, `setFont`, `setForeground`, `setPreferredSize`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/ControlRoomExportOptions.java`

`setControlRoomExportOptions`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/CurrentSchemeExporter.java`

`setDialogTitle`, `setFileSelectionMode`, `setSelectedFile`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java`

`setBackground`, `setBorder`, `setCellRenderer`, `setContinuousLayout`, `setDefaultRole`, `setEnabled`, `setFixedWidth`, `setFocusPainted`, `setForeground`, `setId`, `setMaximumSize`, `setMinimumSize`, `setName`, `setOpaque`, `setPreferredSize`, `setRenderer`, `setResizeWeight`, `setSelected`, `setSelectedIndex`, `setSelectedItem`, `setSelectedValue`, `setSelectionInterval`, `setSelectionMode`, `setText`, `setToolTipText`, `setUnitIncrement`, `setVerticalScrollBarPolicy`, `setVisible`, `setVisibleInPalette`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java`

`setBorder`, `setCurrentDirectory`, `setDetailMode`, `setDialogTitle`, `setEditable`, `setFileSelectionMode`, `setFont`, `setNumbering`, `setOutputParts`, `setScreenFilter`, `setSelected`, `setText`, `setToolTipText`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java`

`setAlignmentX`, `setBorder`, `setBounds`, `setChainController`, `setContinuousLayout`, `setDetailMode`, `setEnabled`, `setForeground`, `setLayout`, `setMargin`, `setMaximumSize`, `setMinimumSize`, `setOccupancyCheck`, `setOnCommitError`, `setOnScreenActivated`, `setOverride`, `setQuickConnectListener`, `setQuickConnectMode`, `setRepeats`, `setResizeWeight`, `setSchemaMode`, `setScreenSource`, `setSelected`, `setStarter`, `setText`, `setToolTipText`, `setUnitIncrement`, `setUnitMode`, `setViewportView`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java`

`setBorder`, `setCamera`, `setCellRenderer`, `setContentMode`, `setDialogTitle`, `setEnabled`, `setFileSelectionMode`, `setForeground`, `setLastCamera`, `setMaskOverlay`, `setModel`, `setName`, `setPreferredSize`, `setRenderer`, `setRepeats`, `setSelected`, `setSelectedFile`, `setSelectedIndex`, `setSelectedItem`, `setShowLabels`, `setText`, `setToolTipText`, `setValue`, `setVisible`, `setWarnings`, `setXMm`, `setYMm`, `setYawDeg`, `setZMm`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/SceneSpecWorkbook.java`

`setSheetOrder`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/ScreensExportOptions.java`

`setScreensExportOptions`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java`

`setAccelerator`, `setActive`, `setAlignmentX`, `setBackground`, `setBorder`, `setBounds`, `setCabinetTypeId`, `setCellRenderer`, `setCollapsed`, `setColor`, `setColorBitDepth`, `setCompact`, `setContinuousLayout`, `setCursor`, `setDefaultCloseOperation`, `setDetailMode`, `setDragEnabled`, `setDropMode`, `setEnabled`, `setFocusable`, `setFont`, `setForeground`, `setIcon`, `setIconTextGap`, `setInspectorDocked`, `setLineWrap`, `setLocation`, `setLocationRelativeTo`, `setMargin`, `setMaximumSize`, `setMinimumSize`, `setModel`, `setMountType`, `setName`, `setOpaque`, `setPosXMm`, `setPreferredSize`, `setRefreshRateHz`, `setRenderer`, `setRenderingHint`, `setRepeats`, `setRigLevelListener`, `setRiggingHoistCapacityKg`, `setRiggingHoistTypeId`, `setRiggingSafetyFactorMin`, `setRiggingTrussLengthMm`, `setRiggingTrussManualLeftOffsetMm`, `setRiggingTrussProfileId`, `setRiggingTrussSymmetricOffset`, `setRootVisible`, `setRowHeight`, `setSelected`, `setSelectedItem`, `setSelectedSurfaceId`, `setSelectionEditor`, `setSelectionMode`, `setSelectionPath`, `setSelectionPaths`, `setShowChains`, `setShowRiggingPoints`, `setShowSurfaces`, `setShowsRootHandles`, `setSize`, `setStepSize`, `setStructureBackRowSegments`, `setStructureBallastRatio`, `setStructureBallastTypeId`, `setStructureBaseExtensionMm`, `setStructureBaseFrameCells`, `setStructureCupTypeId`, `setStructureCurveRadiusMm`, `setStructureCurveType`, `setStructureExtendedBaseSections`, `setStructureFrameCells`, `setStructureFrameTypeId`, `setStructurePeremychkaCells`, `setStructureSeparateTowerCount`, `setStructureTowerCount`, `setStructureTowerGapMm`, `setStructureTowerHeightMm`, `setSurface`, `setSurfaceListener`, `setTagColor`, `setText`, `setTitle`, `setToolTipText`, `setTransferHandler`, `setUnitIncrement`, `setValue`, `setVisible`, `setWrapStyleWord`, `setup`, `setupOf`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setBounds`, `setChainController`, `setContinuousLayout`, `setCursor`, `setDetailMode`, `setEnabled`, `setForeground`, `setLayout`, `setMargin`, `setMaximumSize`, `setMinimumSize`, `setModel`, `setOccupancyCheck`, `setOnCommitError`, `setOnScreenActivated`, `setOpaque`, `setOverride`, `setQuickConnectListener`, `setQuickConnectMode`, `setRenderer`, `setRepeats`, `setResizeWeight`, `setSchemaMode`, `setScreenSource`, `setSelected`, `setSelectedItem`, `setStarter`, `setText`, `setToolTipText`, `setUnitIncrement`, `setUnitMode`, `setViewportView`, `setVisible`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/StageVizWarningsBar.java`

`setBorder`, `setBorderPainted`, `setCellRenderer`, `setContentAreaFilled`, `setFocusable`, `setFont`, `setForeground`, `setPreferredSize`, `setText`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/SurfaceInspectorPanel.java`

`setAlignmentX`, `setBackground`, `setBorder`, `setColor`, `setCount`, `setDepthMm`, `setEditor`, `setEnabled`, `setFont`, `setForeground`, `setHeightMm`, `setIcon`, `setLayout`, `setLensCardId`, `setLineWrap`, `setMaskColorA`, `setMaskColorB`, `setMaximumSize`, `setModel`, `setNotes`, `setOpaque`, `setPresetId`, `setPrototypeDisplayValue`, `setRenderer`, `setResolutionHeight`, `setResolutionWidth`, `setSelectedIndex`, `setSelectedItem`, `setTagColor`, `setText`, `setToolTipText`, `setValue`, `setVisible`, `setWidthMm`, `setWrapStyleWord`

### `app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java`

`setAlignmentX`, `setBorder`, `setCanvas`, `setCaretPosition`, `setCellEditor`, `setCellRenderer`, `setColor`, `setContentPane`, `setContinuousLayout`, `setCurrentDirectory`, `setDialogTitle`, `setEditable`, `setFileSelectionMode`, `setForeground`, `setLayout`, `setLocationRelativeTo`, `setMaskPreviewResolution`, `setMaximumSize`, `setModel`, `setName`, `setOnChanged`, `setPreferredSize`, `setPreferredWidth`, `setRenderer`, `setResizeWeight`, `setRowHeight`, `setSelected`, `setSelectedItem`, `setSelectionMode`, `setShowCircle`, `setShowCorner`, `setShowCross`, `setShowGrid`, `setShowIds`, `setShowLogo`, `setShowNameLabel`, `setShowResolution`, `setText`, `setToolTipText`, `setUnitIncrement`, `setVisible`

## Найденные имена API

`agent.bootstrap`, `agent.guide`, `agent.operations`, `agent.preferences.delete`, `agent.preferences.get`, `agent.preferences.set`, `agent.presence`, `agent.presence.get`, `calc.chains`, `canvas.appearance.get`, `canvas.appearance.update`, `canvas.autoLayout`, `canvas.create`, `canvas.delete`, `canvas.list`, `canvas.place`, `canvas.placement.get`, `canvas.placement.update`, `canvas.render`, `canvas.unplace`, `canvas.update`, `chains.acknowledge`, `chains.auto`, `chains.clear`, `chains.create`, `chains.delete`, `chains.get`, `chains.merge`, `chains.split`, `chains.units`, `chains.update`, `check.scene`, `content.layers.create`, `content.layers.delete`, `content.layers.duplicate`, `content.layers.get`, `content.layers.list`, `content.layers.reorder`, `content.layers.update`, `content.render`, `content.source.get`, `content.sources.formats`, `controller.add`, `controller.assembly`, `controller.backup.set`, `controller.cardBackup.set`, `controller.delete`, `controller.get`, `controller.list`, `controller.reorder`, `controller.replace`, `controller.replacement.preview`, `export.library.json`, `export.library.xlsxTemplate`, `export.mask.png`, `export.network`, `export.novaLct`, `export.project.json`, `export.rigging`, `export.room`, `export.schema.png`, `export.screen.png`, `export.spec.xlsx`, `export.transport`, `library.cabinets`, `library.cabinets.palette.enableAll`, `library.catalog`, `library.entries`, `library.equipment`, `library.interfaces.delete`, `library.interfaces.setDefaultRole`, `library.physical.get`, `library.physical.set`, `mapping.autoLayout`, `mapping.create`, `mapping.delete`, `mapping.duplicate`, `mapping.get`, `mapping.list`, `mapping.rects.set`, `mapping.update`, `model.state`, `model.undo`, `network.addresses`, `network.arrange`, `network.attachments.set`, `network.create`, `network.delete`, `network.detach`, `network.devices.add`, `network.devices.delete`, `network.devices.update`, `network.get`, `network.links.add`, `network.links.delete`, `network.links.update`, `network.render`, `network.schema.import`, `network.schema.preview`, `network.update`, `project.archive`, `project.archive.restore`, `project.create`, `project.delete`, `project.duplicate`, `project.get`, `project.import`, `project.import.preview`, `project.list`, `project.select`, `project.update`, `room.add`, `room.catalog`, `room.create`, `room.delete`, `room.duplicate`, `room.elevation.place`, `room.furniture.overrides`, `room.furniture.update`, `room.get`, `room.list`, `room.loose.update`, `room.rack.place`, `room.rack.preview`, `room.remove`, `room.rename`, `room.render`, `room.run.create`, `room.run.reverse`, `room.run.update`, `room.segment.add`, `room.segment.delete`, `room.segment.lift`, `room.segment.move`, `room.spec`, `room.stack.place`, `room.stack.reorder`, `room.tower.update`, `room.update`, `scene.create`, `scene.delete`, `scene.duplicate`, `scene.get`, `scene.list`, `scene.screenDefaults.get`, `scene.screenDefaults.update`, `scene.select`, `scene.update`, `schema.arrange`, `schema.card.add`, `schema.card.delete`, `schema.card.update`, `schema.edge.create`, `schema.edge.delete`, `schema.edge.update`, `schema.edges.reroute`, `schema.get`, `schema.inspect`, `schema.node.create`, `schema.node.delete`, `schema.node.library.preview`, `schema.node.saveToLibrary`, `schema.node.update`, `schema.nodes.align`, `schema.populate`, `schema.port.layout`, `schema.powerPort.add`, `schema.powerPort.delete`, `schema.powerPort.update`, `schema.render`, `schema.sheet.create`, `schema.sheet.delete`, `schema.sheet.duplicate`, `schema.sheet.update`, `schema.sheets`, `screen.arrange`, `screen.cabinets.add`, `screen.cabinets.align`, `screen.cabinets.get`, `screen.cabinets.move`, `screen.cabinets.update`, `screen.create`, `screen.delete`, `screen.duplicate`, `screen.floor.cells.set`, `screen.floor.get`, `screen.floor.update`, `screen.get`, `screen.groups.create`, `screen.groups.dissolve`, `screen.groups.list`, `screen.groups.update`, `screen.mask.get`, `screen.mask.update`, `screen.modules.get`, `screen.modules.numbering.update`, `screen.move`, `screen.powerSupplies.assign`, `screen.powerSupplies.delete`, `screen.powerSupplies.place`, `screen.receivers.assign`, `screen.receivers.delete`, `screen.receivers.order`, `screen.receivers.place`, `screen.render`, `screen.reorder`, `screen.rigging.get`, `screen.rigging.render`, `screen.rigging.update`, `screen.setCellsHidden`, `screen.settings.get`, `screen.settings.update`, `screen.structure.arrange`, `screen.structure.attach`, `screen.structure.cells.set`, `screen.structure.detach`, `screen.structure.get`, `screen.structure.group.check`, `screen.structure.manual.set`, `screen.structure.pose.update`, `screen.structure.tower.add`, `screen.structure.tower.addFlush`, `screen.structure.tower.delete`, `screen.structure.tower.moveToScreen`, `screen.structure.tower.update`, `screen.structure.update`, `screen.update`, `signal.portBackup.set`, `stage3d.arrangeRow`, `stage3d.camera.activate`, `stage3d.camera.create`, `stage3d.camera.delete`, `stage3d.camera.frame`, `stage3d.camera.last.update`, `stage3d.camera.update`, `stage3d.create`, `stage3d.delete`, `stage3d.duplicate`, `stage3d.get`, `stage3d.list`, `stage3d.placements.update`, `stage3d.sync`, `stage3d.update`, `surface.create`, `surface.delete`, `surface.duplicate`, `surface.fromScreens`, `surface.get`, `surface.groups.assign`, `surface.groups.create`, `surface.groups.delete`, `surface.groups.update`, `surface.list`, `surface.projectors.set`, `surface.toScreen`, `surface.update`, `transport.autoPlace`, `transport.calculate`, `transport.counts.set`, `transport.get`, `transport.placements.move`, `transport.placements.set`, `transport.plan.set`, `transport.render`, `transport.sections.add`, `transport.sections.delete`, `transport.sections.reorder`, `transport.sections.update`, `transport.stack.merge`, `transport.stack.split`, `tz.templates.get`
