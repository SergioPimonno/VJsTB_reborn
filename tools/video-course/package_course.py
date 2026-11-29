"""Write reviewable programme and honest production/coverage status."""
import json, pathlib, subprocess, sys, hashlib
from curriculum import COURSE
from pilot import PILOT

ROOT=pathlib.Path(__file__).resolve().parents[2]
OUT=ROOT/'outputs/video-course-3.0-20261128'
DOC=ROOT/'docs/video-course'
SOURCES={
 'A':['app/src/main/java/com/vjstb/ledscheme/ui/StageSwitcher.java','app/src/main/java/com/vjstb/ledscheme/ui/stage/SetupStagePanel.java'],
 'B':['app/src/main/java/com/vjstb/ledscheme/ui/NewScreenDialog.java','docs/next-version/PRERIG_IMPLEMENTATION_2026-11-28.md'],
 'C':['app/src/main/java/com/vjstb/ledscheme/ui/stage/PowerStagePanel.java','app/src/main/java/com/vjstb/ledscheme/ui/stage/SignalStagePanel.java','docs/receiver-cards/PLAN.md'],
 'D':['app/src/main/java/com/vjstb/ledscheme/ui/SchemaCanvasPanel.java','app/src/main/java/com/vjstb/ledscheme/ui/NetworkManagerPanel.java','GRAPHML_IMPORT_NOTES.md'],
 'E':['app/src/main/java/com/vjstb/ledscheme/ui/stage/VisualizationStagePanel.java','app/src/main/java/com/vjstb/ledscheme/ui/stage/Scene3DStagePanel.java','app/src/main/java/com/vjstb/ledscheme/ui/MappingEditorDialog.java'],
 'F':['STRUCTURE_CALC_NOTES.md','RIGGING_CALC_NOTES.md','VEHICLE_CALC_NOTES.md','docs/control-room-planner/PLAN.md'],
 'G':['app/src/main/java/com/vjstb/ledscheme/ui/stage/OutputStagePanel.java','app/src/main/java/com/vjstb/ledscheme/ui/TzEditorDialog.java','app/src/main/java/com/vjstb/ledscheme/ui/NovaLctImportDialog.java'],
 'H':['app/src/main/java/com/vjstb/ledscheme/ui/MainMenuBar.java','app/src/main/java/com/vjstb/ledscheme/ui/stage/LibrariesStagePanel.java','docs/themes/AGENT_GUIDE.md'],
 'I':['docs/external-api/','docs/1c-integration/WORKFLOW_2026-11-28.md'],
}

def main():
    from finalize_course import finish
    finish()

if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8');main()
