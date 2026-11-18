"""Exercise the actual shaded jar via HTTP and MCP using an isolated synthetic workspace, without windows.
Usage: python smoke-background.py --jar /path/led-scheme.jar --java /path/java --output /path/smoke-runs
Only processes created by this script are stopped. Never connects to the user's running app.
"""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import queue
import secrets
import struct
import subprocess
import threading
import urllib.error
import urllib.request
import uuid


def run(args):
    root = (Path(args.output) / ("run-" + uuid.uuid4().hex[:12])).resolve()
    root.mkdir(parents=True)
    jar = str(Path(args.jar).resolve())
    classpath = jar + (os.pathsep + str(Path(args.test_classpath).resolve()) if args.test_classpath else "")
    flags = [args.java, "-Djava.awt.headless=true", f"-Dave.data={root / 'data'}",
             f"-Dave.app={root}", f"-Duser.home={root}", f"-Djava.io.tmpdir={root}"]
    if args.test_classpath:
        flags.append("-Djava.util.prefs.PreferencesFactory=verification.MemoryPreferencesFactory")
    hidden = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    fixture = Path(__file__).with_name("SmokeFixture.java").resolve()
    with (root / "fixture.log").open("w", encoding="utf-8") as log:
        subprocess.run(flags + ["-cp", classpath, str(fixture), str(root / "workspace.json")],
                       stdout=log, stderr=subprocess.STDOUT, cwd=root, check=True, timeout=45, creationflags=hidden)
    env = dict(os.environ, AVE_API_TOKEN="ave_" + secrets.token_hex(32))
    command = flags + ["-cp", classpath, "com.vjstb.ledscheme.App", "--headless", "--workspace",
                       str(root / "workspace.json"), "--export-dir", str(root / "exports"),
                       "--port", "0", "--scopes", "read,write,export"]
    report = {"directory": str(root), "checks": []}
    with (root / "server.log").open("w", encoding="utf-8") as log:
        process = subprocess.Popen(command, stdout=subprocess.PIPE, stderr=log, text=True, encoding="utf-8",
                                   env=env, cwd=root, creationflags=hidden)
        lines = queue.Queue()
        def read_stdout():
            for line in process.stdout:
                lines.put(line)
        threading.Thread(target=read_stdout, daemon=True).start()
        try:
            hello = json.loads(lines.get(timeout=45))
            url = hello["url"]
            assert url.startswith("http://127.0.0.1:"), hello
            revision = None
            # Never use environment proxy settings for a local test server.
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
            def request(path, body=None, status=200, extra=None):
                headers = {"Authorization": "Bearer " + env["AVE_API_TOKEN"], "Content-Type": "application/json"}
                headers.update(extra or {})
                req = urllib.request.Request(url + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
                try:
                    response = opener.open(req, timeout=45)
                except urllib.error.HTTPError as error:
                    response = error
                with response:
                    assert response.code == status, (path, response.code, response.read().decode())
                    return json.load(response)
            def call(name, params=None):
                nonlocal revision
                body = {"params": params or {}}
                if revision is not None:
                    body["baseRevision"] = revision
                result = request("ops/" + name, body)
                assert result["ok"], result
                revision = result["revision"]
                return result["result"]
            def png(data):
                raw = base64.b64decode(data)
                assert raw[:8] == b"\x89PNG\r\n\x1a\n"
                return raw, struct.unpack(">II", raw[16:24])
            capabilities = request("capabilities")
            assert capabilities["agent"]["bootstrapOperation"] == "agent.bootstrap"
            names = {op["name"] for op in capabilities["operations"]}
            assert {"project.create", "canvas.render", "export.spec.xlsx", "schema.get"} <= names
            report["operations"] = len(names)
            bootstrap = call("agent.bootstrap")
            assert "baseRevision" in bootstrap["instructions"]
            assert "memoryRevision" in bootstrap["engineerPreferencesInstructions"]
            assert {op["name"] for op in bootstrap["operations"]} == names
            assert bootstrap["presenceAvailable"] and bootstrap["presenceOperation"] == "agent.presence"
            presence_revision = revision
            presence = call("agent.presence", {"state": "THINKING", "summary": "Checking synthetic setup", "percent": 10})
            assert len(presence) == 1 and presence[0]["signal"]["state"] == "THINKING"
            assert revision == presence_revision
            assert call("agent.presence.get")[0]["signal"]["percent"] == 10
            assert request("ops/agent.presence", {"params": {"state": "THINKING", "summary": "Invalid progress", "percent": 101}}, 400)["ok"] is False
            report["checks"].append("Ephemeral agent presence, readback, progress validation and unchanged project revision")
            categories = call("library.catalog")
            for category in categories:
                page = call("library.entries", {"category": category["id"], "limit": 1})
                assert page["total"] == category["count"]
            for topic in ("start", "preferences", "reference", "connection"):
                assert call("agent.guide", {"topic": topic})["markdown"]
            report["checks"].append("agent bootstrap, packaged guides, live operation and library catalogs")
            memory = call("agent.preferences.get")
            assert memory["rules"] == []
            saved = call("agent.preferences.set", {"ruleId": "signal.layout", "memoryRevision": memory["memoryRevision"],
                         "text": "Controllers left, screens right", "scope": "engineer", "status": "explicit", "source": "Synthetic engineer instruction"})
            assert call("agent.preferences.get") == saved
            conflict = request("ops/agent.preferences.delete", {"params": {"ruleId": "signal.layout", "memoryRevision": memory["memoryRevision"]}}, 409)
            assert conflict["error"]["code"] == "preferences_conflict"
            report["checks"].append("Engineer preferences persist through API reads and reject stale memory revision")
            project = call("project.create", {"name": "API smoke"})
            call("project.select", {"projectId": project["id"]})
            scene = call("scene.create", {"name": "Small setup"})
            sid = scene["id"]
            call("scene.select", {"sceneId": sid})
            cabinet = call("library.cabinets", {"query": "Smoke"})[0]
            controller = call("library.equipment", {"query": "Smoke"})[0]
            screen = call("screen.create", {"sceneId": sid, "name": "Main", "cabinetTypeId": cabinet["id"], "rows": 2, "cols": 3})
            screen_id = screen["id"]
            main_controller = call("controller.add", {"sceneId": sid, "screenId": screen_id, "presetId": controller["id"]})
            for mode in ("power", "signal"):
                call("chains.auto", {"sceneId": sid, "screenId": screen_id, "mode": mode, "maxCabinets": 2})
            cells = call("screen.get", {"screenId": screen_id})["cells"]
            assert len(cells) == 6 and all(c["powerChainId"] and c["signalChainId"] for c in cells)
            canvas = call("canvas.create", {"sceneId": sid, "name": "Canvas", "widthPx": 800, "heightPx": 600})
            cp = {"sceneId": sid, "canvasId": canvas["id"]}
            assert call("canvas.autoLayout", cp)["fits"]
            assert call("check.scene", {"sceneId": sid}) == []
            report["checks"].append("Built empty project: 2x3 screen, controller, power/signal chains, canvas; readback and check.scene")
            controller_depth = call("model.state")["undoDepth"]
            controller_chains = call("chains.get", {"sceneId": sid, "mode": "signal"})
            backup = call("controller.add", {"sceneId": sid, "screenId": screen_id, "presetId": controller["id"]})
            ci = {"sceneId": sid, "controllerId": main_controller["id"]}
            call("controller.backup.set", dict(ci, backupControllerId=backup["id"]))
            assert all(c["backupPort"] == c["port"] + 4 for c in call("chains.get", {"sceneId": sid, "mode": "signal"}))
            preview = call("controller.replacement.preview", dict(ci, presetId=controller["id"]))
            assert preview["reservationsToClear"] == ["controller:" + main_controller["id"]]
            call("controller.backup.set", dict(ci, clear=True))
            assert call("controller.replace", dict(ci, presetId=controller["id"]))["deletedChainIds"] == []
            call("signal.portBackup.set", {"sceneId": sid, "port": 1, "backupPort": 5})
            call("controller.reorder", {"sceneId": sid, "controllerId": backup["id"], "beforeControllerId": main_controller["id"]})
            first = call("chains.get", {"sceneId": sid, "mode": "signal"})[0]
            assert first["port"] == 5 and first["backupPort"] == 1
            call("controller.delete", ci)
            assert all(c["port"] is None for c in call("chains.get", {"sceneId": sid, "mode": "signal"}))
            card_preset = call("library.equipment", {"query": "API controller cards"})[0]
            assembly = call("controller.assembly", {"presetId": card_preset["id"]})
            template = assembly["templates"][0]["id"]
            cards_controller = call("controller.add", {"sceneId": sid, "screenId": screen_id, "presetId": card_preset["id"], "cardOrder": [template, template]})
            card_params = {"sceneId": sid, "controllerId": cards_controller["id"]}
            card_link = dict(card_params, poolIndex=0, backupControllerId=cards_controller["id"], backupPoolIndex=1)
            call("controller.cardBackup.set", card_link)
            call("controller.cardBackup.set", card_link)
            assert call("controller.get", card_params)["cardBackupLinks"]["0"]["poolIndex"] == 1
            call("model.undo", {"count": call("model.state")["undoDepth"] - controller_depth})
            assert call("chains.get", {"sceneId": sid, "mode": "signal"}) == controller_chains
            assert len(call("controller.list", {"sceneId": sid})) == 1
            report["checks"].append("Controller assemblies, replacement preview, all three reserve levels, reorder/delete port identity and complete undo")
            mask_params = {"sceneId": sid, "screenId": screen_id}
            mask_before = call("screen.mask.get", mask_params)
            call("screen.mask.update", dict(mask_params, colorA=0x102030, colorB=0xa0b0c0, mesh=True))
            assert call("screen.mask.get", mask_params)["background"] == "CUSTOM"
            call("model.undo")
            assert call("screen.mask.get", mask_params) == mask_before
            call("canvas.appearance.update", dict(cp, dropShadow=True))
            placement = call("canvas.list", {"sceneId": sid})[0]["placements"][0]
            placement_params = dict(cp, placementId=placement["placementId"])
            call("canvas.placement.update", dict(placement_params, showCircle=True, showCorner=True))
            assert call("canvas.placement.get", placement_params)["showCircle"]
            sheet = call("schema.sheet.create", {"sceneId": sid, "mode": "SIGNAL", "name": "Agent diagram"})["sheet"]
            sheet_params = {"sceneId": sid, "sheetId": sheet["id"]}
            source = call("schema.node.create", dict(sheet_params, type="SERVER", label="Media", x=10, y=10))
            target = call("schema.node.create", dict(sheet_params, type="SCREEN", label="Main", screenId=screen_id, x=400, y=10))
            source = call("schema.card.add", dict(sheet_params, nodeId=source["id"], name="Outputs",
                          ports=[{"connectorType": "HDMI", "direction": "OUT", "count": 1}]))
            card = source["cards"][0]
            appearance = call("schema.node.update", dict(sheet_params, nodeId=source["id"], type="CONVERTER"))
            assert appearance["type"] == "CONVERTER" and appearance["cards"] == source["cards"]
            call("model.undo")
            library_params = dict(sheet_params, nodeId=source["id"], name="API reusable equipment")
            assert call("schema.node.library.preview", library_params)["canSave"]
            template = call("schema.node.saveToLibrary", dict(library_params, description="Synthetic library save"))["preset"]
            assert template["cards"][0]["ports"][0]["id"] != card["ports"][0]["id"]
            assert call("library.entries", {"category": "equipment", "id": template["id"]})["records"][0] == template
            assert request("ops/schema.node.saveToLibrary", {"params": library_params, "baseRevision": revision}, 409)["error"]["code"] == "preset_exists"
            replaced = call("schema.node.saveToLibrary", dict(library_params, replacePresetId=template["id"]))
            assert replaced["replaced"] and replaced["preset"]["id"] == template["id"]
            report["checks"].append("Node appearance undo and personal-library preview/save/readback/explicit replacement with independent socket IDs")
            edge = call("schema.edge.create", dict(sheet_params, fromNodeId=source["id"], fromPortId=card["ports"][0]["id"], toNodeId=target["id"]))
            call("schema.edge.update", dict(sheet_params, edgeId=edge["id"], wireType="HDMI", wireCount=1, lengthM=5, color=0x00aa00))
            remove = dict(sheet_params, nodeId=source["id"], cardId=card["id"])
            assert request("ops/schema.card.delete", {"params": remove}, 409)["error"]["code"] == "ports_connected"
            graph = call("schema.inspect", sheet_params)
            assert len(graph["nodes"]) == 2 and len(graph["edges"]) == 1
            call("schema.card.delete", dict(remove, disconnect=True))
            assert call("schema.inspect", sheet_params)["edges"] == []
            call("model.undo")
            assert call("schema.inspect", sheet_params) == graph
            report["checks"].append("Mask/placement updates, diagram cards/edges, connected-port guard and atomic undo via HTTP")
            original_state = call("model.state")
            copied = call("project.duplicate", {"projectId": project["id"], "name": "Agent independent copy"})
            copy_scene = call("scene.list", {"projectId": copied["id"]})[0]
            assert copy_scene["id"] != sid and not copied["current"]
            copy_details = call("scene.get", {"sceneId": copy_scene["id"]})
            assert copy_details["screens"][0]["id"] != screen_id and copy_details["schemaNodes"] == 2
            current = call("model.state")
            for key in ("currentProject", "currentScene", "undoDepth", "undoLabels"):
                assert current[key] == original_state[key]
            assert current.get("currentScreen") == original_state.get("currentScreen")
            report["checks"].append("Full independent project duplicate through HTTP, fresh scene/screen ids and preserved selection/undo")
            call("project.update", {"projectId": copied["id"], "name": "Temporary copy", "description": "Lifecycle smoke"})
            temporary = call("scene.create", {"projectId": copied["id"], "name": "Temporary scene"})
            call("scene.update", {"sceneId": temporary["id"], "name": "First scene", "orderIndex": 0})
            assert call("project.get", {"projectId": copied["id"]})["scenes"][0]["id"] == temporary["id"]
            scene_copy = call("scene.duplicate", {"sceneId": sid, "targetProjectId": copied["id"], "name": "Another complete stage"})
            assert scene_copy["screenCount"] == 1 and scene_copy["id"] != sid
            call("scene.delete", {"sceneId": temporary["id"]})
            assert len(call("project.get", {"projectId": copied["id"]})["scenes"]) == 2
            call("project.delete", {"projectId": copied["id"]})
            current = call("model.state")
            for key in ("currentProject", "currentScene", "undoDepth", "undoLabels"):
                assert current[key] == original_state[key]
            assert current.get("currentScreen") == original_state.get("currentScreen")
            report["checks"].append("Explicit project/scene targets: metadata, order, scene copy and local deletion preserve engineer context")
            screen_params = {"sceneId": sid, "screenId": screen_id}
            settings = call("screen.settings.get", screen_params)
            edited = call("screen.settings.update", dict(screen_params, notes="Dictated brief", mountType="FLOOR", refreshRateHz=50, tagColor="BLUE"))
            assert edited["mountType"] == "FLOOR" and edited["refreshRateHz"] == 50
            call("model.undo")
            assert call("screen.settings.get", screen_params) == settings
            geometry = call("screen.cabinets.get", screen_params)
            cabinet_id = geometry["cabinets"][0]["id"]
            call("screen.cabinets.update", dict(screen_params, edits=[{"cabinetId": cabinet_id, "offsetXMm": 25, "rotation": 90, "hidden": True}]))
            assert call("screen.cabinets.get", screen_params)["cabinets"][0]["hidden"]
            call("model.undo")
            assert call("screen.cabinets.get", screen_params) == geometry
            assert request("ops/screen.cabinets.move", {"params": dict(screen_params, cabinetIds=[cabinet_id], dRow=0, dCol=1)}, 409)["error"]["code"] == "cells_occupied"
            # Atomic rollback notifies the model and can advance revision even though the data is unchanged.
            assert call("screen.cabinets.get", screen_params) == geometry
            call("screen.cabinets.move", dict(screen_params, cabinetIds=[cabinet_id], dRow=0, dCol=-1))
            call("model.undo")
            assert call("screen.cabinets.get", screen_params) == geometry
            call("screen.cabinets.add", dict(screen_params, cells=[{"row": -1, "col": -1}]))
            call("model.undo")
            assert call("screen.cabinets.get", screen_params) == geometry
            call("scene.screenDefaults.update", {"sceneId": sid, "cabinetTypeId": geometry["cabinets"][0]["effectiveCabinetTypeId"], "mountType": "FLOOR", "refreshRateHz": 50})
            temporary_screen = call("screen.create", {"sceneId": sid, "name": "Defaults check", "rows": 1, "cols": 1})
            assert call("screen.settings.get", {"sceneId": sid, "screenId": temporary_screen["id"]})["mountType"] == "FLOOR"
            call("screen.delete", {"sceneId": sid, "screenId": temporary_screen["id"]})
            call("scene.screenDefaults.update", {"sceneId": sid, "resetFields": ["cabinetTypeId", "mountType", "refreshRateHz"]})
            template = call("screen.duplicate", {"sceneId": sid, "screenIds": [screen_id]})[0]
            group = call("screen.groups.create", {"sceneId": sid, "screenIds": [screen_id, template["id"]], "name": "Stage"})[0]
            call("screen.groups.update", {"sceneId": sid, "groupId": group["id"], "tagColor": "GREEN", "collapsed": True})
            assert call("screen.groups.list", {"sceneId": sid})[0]["collapsed"]
            call("model.undo")
            call("screen.reorder", {"sceneId": sid, "screenIds": [template["id"]], "beforeScreenId": screen_id})
            call("model.undo")
            call("screen.groups.dissolve", {"sceneId": sid, "groupIds": [group["id"]]})
            call("screen.delete", {"sceneId": sid, "screenId": template["id"]})
            assert call("screen.cabinets.get", screen_params) == geometry
            assert call("check.scene", {"sceneId": sid}) == []
            report["checks"].append("Screen settings, cell geometry/hidden state, move/add guards and undo, future-only defaults, groups, ordering and UI template duplicate")
            rigging = call("screen.rigging.get", screen_params)
            loads = call("screen.rigging.update", dict(screen_params, hoistCapacityKg=1000, trussLengthMm=2500, autoPoints=True, notes="Rigging smoke"))
            assert loads["settings"]["pointsCount"] == loads["suggestedPoints"]
            assert loads["calculation"]["totalWeightWithHardwareKg"] > 0
            call("model.undo")
            assert call("screen.rigging.get", screen_params) == rigging
            floor_before = call("screen.floor.get", screen_params)
            floor = call("screen.floor.update", dict(screen_params, teethPerCabinet=3))
            assert floor["calculation"]["frameCount"] > 0
            cell = floor["cells"][0]
            call("screen.floor.cells.set", dict(screen_params, cells=[{"row": cell["row"], "col": cell["col"], "hidden": True}]))
            assert call("screen.floor.get", screen_params)["calculation"]["frameCount"] == floor["calculation"]["frameCount"] - 1
            call("model.undo")
            assert call("screen.floor.get", screen_params) == floor
            call("model.undo")
            assert call("screen.floor.get", screen_params) == floor_before
            structure_before = call("screen.structure.get", screen_params)
            structure = call("screen.structure.update", dict(screen_params, towerHeightMm=3000, autoCounts=True, ballastRatio=0.8, screenElevationMm=200, notes="Structure smoke"))
            assert structure["frames"] and structure["calculation"]["totalFrameCount"] > 0
            manual_depth = call("model.state")["undoDepth"]
            call("screen.structure.manual.set", dict(screen_params, enabled=True))
            tower = call("screen.structure.tower.add", dict(screen_params, anchorXMm=4000, anchorZMm=-2000, yawDeg=25))["towerIndex"]
            manual = call("screen.structure.tower.update", dict(screen_params, towerIndex=tower, elevationMm=180, pitchDeg=12, rollDeg=-9))
            neighbour = call("screen.create", {"sceneId": sid, "name": "Tower transfer target", "rows": 2, "cols": 3, "cabinetTypeId": geometry["cabinets"][0]["effectiveCabinetTypeId"], "mountType": "STRUCTURE"})
            neighbour_params = {"sceneId": sid, "screenId": neighbour["id"]}
            call("screen.structure.update", dict(neighbour_params, towerHeightMm=3000, autoCounts=True))
            call("screen.structure.manual.set", dict(neighbour_params, enabled=True))
            call("screen.structure.attach", dict(neighbour_params, referenceScreenId=screen_id, toRight=True, interiorAngleDeg=120))
            call("screen.structure.pose.update", dict(screen_params, xMm=1500, zMm=400, yawDeg=30))
            assert call("screen.structure.get", neighbour_params)["pose"]["attachRefId"] == screen_id
            moved = call("screen.structure.tower.moveToScreen", dict(screen_params, towerIndex=tower, targetScreenId=neighbour["id"]))
            transferred = moved["target"]["towerPlacements"][moved["towerIndex"]]
            assert transferred["elevationMm"] == 180 and transferred["pitchDeg"] == 12 and transferred["rollDeg"] == -9
            call("model.undo")
            base_frame = manual["baseFrames"][0]
            before_cells = call("screen.structure.get", screen_params)
            call("screen.structure.cells.set", dict(screen_params, edits=[{"kind": "BASE", "towerIndex": base_frame["towerIndex"], "index": base_frame["sectionIndex"], "hidden": True}]))
            call("model.undo")
            assert call("screen.structure.get", screen_params) == before_cells
            assert "warnings" in call("screen.structure.group.check", {"sceneId": sid, "screenIds": [screen_id, neighbour["id"]]})
            call("model.undo", {"count": call("model.state")["undoDepth"] - manual_depth})
            assert call("screen.structure.get", screen_params) == structure
            report["checks"].append("Manual towers, full-pose owner transfer, screen attachments, detail edits, group checks and cross-screen undo")
            call("model.undo")
            assert call("screen.structure.get", screen_params) == structure_before
            report["checks"].append("Rigging loads/truss kit, floor manual frames and unsupported cells, structure regeneration; complete undo of mount settings")
            modular_depth = call("model.state")["undoDepth"]
            module = call("library.cabinets", {"query": "API module"})[0]
            card_type = call("library.entries", {"category": "receiverCards", "query": "API card8"})["records"][0]
            psu_type = call("library.entries", {"category": "powerSupplies", "query": "API supply8"})["records"][0]
            modular = call("screen.create", {"sceneId": sid, "name": "Modular", "cabinetTypeId": module["id"], "rows": 2, "cols": 4})
            mp = {"sceneId": sid, "screenId": modular["id"]}
            rect = {"row0": 0, "col0": 0, "row1": 1, "col1": 3}
            cards = call("screen.receivers.assign", dict(mp, receiverCardTypeId=card_type["id"], mode="AUTO", rect=rect, width=2, height=2))
            assert len(cards["report"]["createdIds"]) == 2 and cards["modules"]["checks"]["receiversOk"]
            card = cards["modules"]["receiverCards"][0]
            call("screen.receivers.order", dict(mp, cardId=card["id"], mode="REPLACE", moduleIds=[card["moduleIds"][-1]]))
            assert not call("screen.modules.get", mp)["checks"]["receiversOk"]
            call("screen.receivers.order", dict(mp, cardId=card["id"], mode="TEMPLATE"))
            call("screen.modules.numbering.update", dict(mp, corner="BOTTOM_RIGHT", axis="COLUMNS", snake=True))
            call("screen.receivers.place", dict(mp, cardId=card["id"], moduleId=card["moduleIds"][-1]))
            supplies = call("screen.powerSupplies.assign", dict(mp, powerSupplyTypeId=psu_type["id"], mode="AUTO", rect=rect, maxWidth=2, maxHeight=1))
            assert len(supplies["report"]["createdIds"]) == 4 and supplies["modules"]["checks"]["powerSuppliesOk"]
            supply = supplies["modules"]["powerSupplies"][0]
            call("screen.powerSupplies.place", dict(mp, supplyId=supply["id"], moduleId=supply["moduleIds"][-1]))
            modular_before = call("screen.modules.get", mp)
            chain_depth = call("model.state")["undoDepth"]
            supply_units = call("chains.units", dict(mp, mode="power"))
            assert len(supply_units) == 4 and all(u["kind"] == "POWER_SUPPLY" for u in supply_units)
            route = [u["id"] for u in supply_units]
            wired = call("chains.create", {"sceneId": sid, "mode": "power", "unitIds": route, "phase": 2})
            assert wired["unitIds"] == route and not wired["load"]["overloaded"]
            call("chains.update", {"sceneId": sid, "mode": "power", "chainId": wired["id"], "color": 0x123456})
            split = call("chains.split", {"sceneId": sid, "mode": "power", "chainId": wired["id"], "afterIndex": 1})
            merged = call("chains.merge", {"sceneId": sid, "mode": "power", "chainIds": [c["id"] for c in split]})
            assert merged["unitIds"] == route and merged["color"] == 0x123456
            call("controller.add", dict(mp, presetId=controller["id"]))
            signal_wiring = call("chains.auto", dict(mp, mode="signal", maxCabinets=1))
            assert len(signal_wiring) == 2
            signals_before = call("chains.get", {"sceneId": sid, "mode": "signal"})
            assert call("chains.clear", dict(mp, mode="signal")) == 2
            call("model.undo")
            assert call("chains.get", {"sceneId": sid, "mode": "signal"}) == signals_before
            call("model.undo", {"count": call("model.state")["undoDepth"] - chain_depth})
            assert call("screen.modules.get", mp) == modular_before
            report["checks"].append("Manual PSU chain, color, split/merge and modular signal auto/clear with atomic undo")
            call("screen.powerSupplies.delete", dict(mp, supplyIds=[supply["id"]]))
            assert call("screen.modules.get", mp)["powerAutoAreas"] == []
            call("model.undo")
            assert call("screen.modules.get", mp) == modular_before
            call("screen.receivers.delete", dict(mp, cardIds=[card["id"]]))
            call("model.undo")
            assert call("screen.modules.get", mp) == modular_before
            call("model.undo", {"count": call("model.state")["undoDepth"] - modular_depth})
            assert all(s["id"] != modular["id"] for s in call("scene.get", {"sceneId": sid})["screens"])
            report["checks"].append("Receiver/PSU assignment, module numbering/order/place, output checks, auto-area removal and atomic undo")
            surface_depth = call("model.state")["undoDepth"]
            surface = call("surface.create", {"sceneId": sid, "name": "Projection", "widthMm": 4000, "heightMm": 2000,
                                              "resolutionWidth": 256, "resolutionHeight": 128, "heightMultiplier": 1,
                                              "colorA": 0x123456, "colorB": 0xaabbcc})
            sp = {"sceneId": sid, "surfaceId": surface["id"]}
            projector = call("library.entries", {"category": "equipment", "query": "API projector"})["records"][0]
            call("surface.projectors.set", dict(sp, projectors=[{"presetId": projector["id"], "lensCardId": projector["cards"][0]["id"], "count": 2}]))
            call("canvas.place", dict(cp, screenId=surface["id"], x=400, y=300))
            assert call("surface.get", sp)["references"]["canvasIds"] == [canvas["id"]]
            duplicate = call("surface.duplicate", dict(sp, name="Projection copy"))
            group = call("surface.groups.create", {"sceneId": sid, "surfaceIds": [surface["id"], duplicate["id"]], "name": "Projections"})["groups"][0]
            call("surface.groups.update", {"sceneId": sid, "groupId": group["id"], "tagColor": "RED", "hiddenInSetup": True})
            assert call("surface.get", sp)["tagColor"] == "RED"
            preview = call("screen.render", {"screenId": surface["id"], "maxWidth": 128, "maxHeight": 96})
            assert preview["sourceWidth"] == 256 and png(preview["data"])[1][0] <= 128
            surface_export = call("export.mask.png", {"screenId": surface["id"]})
            for exported in surface_export["files"]:
                assert hashlib.sha256(Path(exported["path"]).read_bytes()).hexdigest() == exported["sha256"]
            report["surfaceMaskExport"] = surface_export
            before_surface = call("surface.get", sp)
            call("surface.toScreen", dict(sp, cabinetTypeId=cabinet["id"], rows=1, cols=2, discardProjectors=True))
            assert any(p["screenId"] == surface["id"] for p in call("canvas.list", {"sceneId": sid})[0]["placements"])
            call("model.undo")
            assert call("surface.get", sp) == before_surface
            call("surface.delete", {"sceneId": sid, "surfaceIds": [surface["id"], duplicate["id"]]})
            assert call("surface.list", {"sceneId": sid})["surfaces"] == []
            call("model.undo", {"count": call("model.state")["undoDepth"] - surface_depth})
            assert call("surface.list", {"sceneId": sid})["surfaces"] == []
            report["checks"].append("Projection geometry/masks, projector lenses, groups, duplication, canvas identity, conversion/delete undo and real PNG")
            stage_depth = call("model.state")["undoDepth"]
            stage = call("stage3d.create", {"sceneId": sid, "name": "3D smoke"})
            vp = {"sceneId": sid, "layoutId": stage["layout"]["id"]}
            call("stage3d.update", dict(vp, floorWidthMm=18000, floorDepthMm=16000, maskOverlay=True, showLabels=False))
            call("stage3d.placements.update", dict(vp, edits=[{"screenId": screen_id, "xMm": 1200, "yMm": 300, "zMm": -400, "yawDeg": 30}]))
            posed = call("stage3d.get", vp)
            assert posed["layout"]["placements"][0]["xMm"] == 1200
            assert posed["geometry"][0]["cabinetCount"] > 0
            read_before = call("model.state")
            frame = call("stage3d.camera.frame", dict(vp, screenIds=[screen_id], aspect=16/9, fovDeg=50))
            assert call("model.state") == read_before and "id" not in frame
            camera = call("stage3d.camera.create", dict(vp, name="Framed", **frame))
            call("stage3d.camera.activate", dict(vp, cameraId=camera["id"]))
            with_camera = call("stage3d.get", vp)
            call("stage3d.camera.update", dict(vp, cameraId=camera["id"], xMm=321))
            assert call("stage3d.get", vp)["layout"]["lastCamera"] == with_camera["layout"]["lastCamera"]
            call("model.undo")
            assert call("stage3d.get", vp) == with_camera
            copied_stage = call("stage3d.duplicate", dict(vp, name="3D copy"))
            call("stage3d.delete", vp)
            call("model.undo")
            assert call("stage3d.get", vp) == with_camera
            call("model.undo", {"count": call("model.state")["undoDepth"] - stage_depth})
            assert call("stage3d.list", {"sceneId": sid}) == []
            report["checks"].append("3D layouts, physical placements, floor/mask settings, read-only framing, independent cameras and complete lifecycle undo")
            content_depth = call("model.state")["undoDepth"]
            mapping = call("mapping.create", {"sceneId": sid, "name": "Content feed", "mode": "FULL_FRAME", "widthPx": 256, "heightPx": 128})
            mapping_params = {"sceneId": sid, "mappingId": mapping["id"]}
            call("mapping.autoLayout", dict(mapping_params, mode="ROW", screenIds=[screen_id]))
            layer = call("content.layers.create", {"sceneId": sid, "sourcePath": surface_export["files"][0]["path"],
                        "projection": "MAPPING", "mappingId": mapping["id"], "fit": "STRETCH", "startSec": 2, "durationSec": 3})
            layer_params = {"sceneId": sid, "layerId": layer["id"]}
            content_state = call("model.state")
            source = call("content.source.get", layer_params)
            assert source["state"] == "OPEN" and source["width"] == 256 and source["height"] == 128
            content_before = call("content.render", {"sceneId": sid, "screenId": screen_id, "timeSec": 0, "maxWidth": 320, "maxHeight": 240})
            content_active = call("content.render", {"sceneId": sid, "screenId": screen_id, "timeSec": 2, "maxWidth": 320, "maxHeight": 240})
            assert png(content_active["data"])[1][0] <= 320 and content_before["data"] != content_active["data"]
            assert call("model.state") == content_state
            copied_layer = call("content.layers.duplicate", dict(layer_params, name="Content top"))
            call("content.layers.update", {"sceneId": sid, "layerId": copied_layer["id"], "opacity": 40, "trimInSec": 0.5})
            call("content.layers.reorder", {"sceneId": sid, "layerIds": [copied_layer["id"], layer["id"]]})
            before_mapping = call("mapping.get", mapping_params)
            call("mapping.rects.set", dict(mapping_params, rects=[{"screenId": screen_id, "x": 0.25, "w": 0.5, "rotation": 90, "flipX": True}]))
            call("model.undo")
            assert call("mapping.get", mapping_params) == before_mapping
            call("mapping.delete", mapping_params)
            assert "mappingId" not in call("content.layers.get", layer_params)
            call("model.undo")
            assert call("content.layers.get", layer_params)["mappingId"] == mapping["id"]
            content_mcp = request("mcp", {"jsonrpc": "2.0", "id": 30, "method": "tools/call", "params": {"name": "content_render", "arguments": {"sceneId": sid, "screenId": screen_id, "timeSec": 2}}})["result"]
            assert content_mcp["content"][0]["type"] == "image"
            png(content_mcp["content"][0]["data"])
            call("model.undo", {"count": call("model.state")["undoDepth"] - content_depth})
            assert call("content.layers.list", {"sceneId": sid})["layers"] == [] and call("mapping.list", {"sceneId": sid})["mappings"] == []
            report["checks"].append("Media source diagnostics, layers/timeline/order, Feed mapping transforms, native MCP content PNG and dependent-reference undo")
            scene_depth = call("model.state")["undoDepth"]
            room_case = call("room.catalog", {"query": "API rack case"})["records"][0]
            rack_unit = call("room.catalog", {"query": "API rack unit"})["records"][0]
            room = call("room.create", {"sceneId": sid, "name": "FOH"})
            rp = {"sceneId": sid, "layoutId": room["layout"]["id"]}
            call("room.update", dict(rp, roomWidthCm=1000, roomDepthCm=800))
            tower = call("room.add", dict(rp, ref=room_case["ref"]))["action"]["selection"]["id"]
            segment = call("room.get", rp)["layout"]["towers"][0]["segments"][0]["id"]
            slot = dict(rp, towerId=tower, segmentId=segment, ref=rack_unit["ref"], u0=0)
            assert call("room.rack.preview", slot)["ok"]
            rack_item = call("room.rack.place", slot)["action"]["id"]
            assert not call("room.rack.preview", slot)["ok"]
            assert call("room.get", rp)["calculation"]["totals"]["powerW"] == 200
            room_before = call("room.get", rp)["layout"]
            stacked = call("room.stack.place", dict(rp, towerId=tower, itemId=rack_item))["action"]
            assert stacked["id"] == rack_item
            call("room.undo", rp)
            assert call("room.get", rp)["layout"] == room_before
            call("room.redo", rp)
            call("room.undo", rp)
            run = call("room.run.create", dict(rp, kind="net", points=[{"x": 0, "y": 0}, {"x": 300, "y": 100}], snap=False))["action"]["runId"]
            call("room.run.reverse", dict(rp, runId=run))
            call("room.undo", rp)
            call("room.undo", rp)
            assert call("room.get", rp)["layout"] == room_before
            room_read_state = call("model.state")
            for view in ("PLAN", "ELEVATION", "RACKS_FRONT", "RACKS_TOP"):
                output = call("room.render", dict(rp, view=view, maxWidth=320, maxHeight=240))
                assert png(output["data"])[1][0] <= 320
            room_spec = call("room.spec", rp)["text"]
            room_export = call("export.room", dict(rp, maxWidth=640, maxHeight=480))
            assert len(room_export["files"]) == 5
            assert (Path(room_export["directory"]) / "specification.txt").read_text(encoding="utf-8") == room_spec
            for f in room_export["files"]:
                assert hashlib.sha256(Path(f["path"]).read_bytes()).hexdigest() == f["sha256"]
            assert call("model.state") == room_read_state
            report["roomExport"] = room_export
            report["checks"].append("Four bounded planner PNG views, print style, same text specification and SHA256 export package without state changes")
            room_copy = call("room.duplicate", dict(rp, name="FOH copy"))["layout"]["id"]
            call("room.tower.update", {"sceneId": sid, "layoutId": room_copy, "towerId": tower, "xCm": 500, "snap": False})
            assert call("room.get", rp)["layout"] == room_before
            call("room.delete", {"sceneId": sid, "layoutId": room_copy})
            call("room.delete", rp)
            assert call("room.list", {"sceneId": sid}) == [] and call("model.state")["undoDepth"] == scene_depth
            report["checks"].append("Planner catalog/calculations, exact occupied slots, item-preserving stack transfer, runs, shared room undo/redo and independent layout copy")
            network_depth = call("model.state")["undoDepth"]
            np = {"sceneId": sid}
            net_a = call("network.create", dict(np, name="Admin"))["changedId"]
            net_b = call("network.create", dict(np, name="Content"))["changedId"]
            device_a = call("network.devices.add", dict(np, source="CUSTOM", networkId=net_a, customLabel="Server"))["changedId"]
            device_b = call("network.devices.add", dict(np, source="CUSTOM", networkId=net_a, customLabel="Switch"))["changedId"]
            call("network.attachments.set", dict(np, deviceId=device_a, attachments=[{"networkId": net_a, "ipAddress": "192.0.2.10", "ports": [1, 2]}, {"networkId": net_b, "ipAddress": "198.51.100.10", "ports": [3, 4]}]))
            call("network.attachments.set", dict(np, deviceId=device_b, attachments=[{"networkId": net_a, "ipAddress": "192.0.2.10"}]))
            assert sum(row["conflict"] for row in call("network.addresses", np)) == 2
            network_link = call("network.links.add", dict(np, fromDeviceId=device_a, fromPort=1, toDeviceId=device_b, toPort=1, waypoints=[{"x": 2000, "y": 1500}, {"x": -500, "y": -300}]))["changedId"]
            read_state = call("model.state")
            network_image = call("network.render", dict(np, maxWidth=320, maxHeight=240))
            assert network_image["sourceWidth"] > 2500 and png(network_image["data"])[1][0] <= 320
            network_mcp = request("mcp", {"jsonrpc": "2.0", "id": 41, "method": "tools/call", "params": {"name": "network_render", "arguments": np}})["result"]
            assert network_mcp["content"][0]["type"] == "image"
            network_exports = []
            for fmt in ("PNG", "JPG", "WEBP", "PDF"):
                manifest = call("export.network", dict(np, format=fmt, maxWidth=640, maxHeight=480))
                for f in manifest["files"]:
                    assert hashlib.sha256(Path(f["path"]).read_bytes()).hexdigest() == f["sha256"]
                network_exports.append(manifest)
            report["networkExports"] = network_exports
            assert call("model.state") == read_state
            request("ops/network.update", {"params": dict(np, networkId=net_a, name="Missing revision")}, 400)
            before_invalid = call("network.get", np)
            request("ops/network.links.update", {"params": dict(np, linkId=network_link, toPort=99), "baseRevision": revision}, 409)
            assert call("network.get", np) == before_invalid
            call("network.arrange", dict(np, networkId=net_a))
            call("network.delete", dict(np, networkId=net_a, cascade=True))
            assert len(call("network.get", np)["devices"]) == 1
            call("network.delete", dict(np, networkId=net_b, cascade=True))
            assert call("network.get", np)["devices"] == []
            assert call("model.state")["undoDepth"] == network_depth
            report["checks"].append("Network membership/addresses/conflicts, port integrity and atomic errors, bounded routes, MCP image and four native export formats without live probes")
            transport_depth = call("model.state")["undoDepth"]
            freight = call("library.entries", {"category": "cases", "query": "API freight case"})["records"][0]
            van = call("library.entries", {"category": "vehicles", "query": "API van"})["records"][0]
            tp = {"sceneId": sid}
            call("transport.counts.set", dict(tp, rows=[{"caseTypeId": freight["id"], "count": 6}]))
            assert call("transport.calculate", tp)["recommendedVehicleTypeId"] == van["id"]
            call("transport.sections.add", dict(tp, vehicleTypeId=van["id"]))
            call("transport.sections.add", dict(tp, vehicleTypeId=van["id"]))
            packed = call("transport.autoPlace", dict(tp, sectionIndex=0))
            assert packed["placed"][freight["id"]] == 6 and packed["checks"] == []
            call("transport.stack.split", dict(tp, sectionIndex=0, placementIndex=0, count=1, targetSectionIndex=1, xMm=0, yMm=0))
            assert call("transport.get", tp)["placed"][freight["id"]] == 6
            call("transport.placements.move", dict(tp, sectionIndex=1, placementIndex=0, targetSectionIndex=0, xMm=1800, yMm=0))
            call("transport.stack.merge", dict(tp, sectionIndex=0, placementIndex=2, targetPlacementIndex=0))
            call("transport.autoPlace", dict(tp, sectionIndex=0, replace=True, preferVertical=True))
            assert all(x["vertical"] and x["stackCount"] == 1 for x in call("transport.get", tp)["sections"][0]["placements"])
            read_state = call("model.state")
            output = call("transport.render", dict(tp, sectionIndex=0, maxWidth=320, maxHeight=240))
            assert png(output["data"])[1][0] <= 320
            exported = call("export.transport", dict(tp, sectionIndices=[0], maxWidth=640, maxHeight=480))
            assert len(exported["files"]) == 1
            for f in exported["files"]:
                assert hashlib.sha256(Path(f["path"]).read_bytes()).hexdigest() == f["sha256"]
            assert call("model.state") == read_state
            report["transportExport"] = exported
            request("ops/transport.sections.delete", {"params": dict(tp, sectionIndex=1)}, 400)
            call("transport.plan.set", dict(tp, sections=[]))
            call("transport.counts.set", dict(tp, rows=[]))
            assert call("model.state")["undoDepth"] == transport_depth
            report["checks"].append("Transport budgets/recommendation, multi-vehicle pack/split/move/merge without case loss, upright PNG/export and mandatory revision")
            before = call("model.state")
            for mode in ("mask", "power", "signal"):
                image = call("screen.render", {"screenId": screen_id, "mode": mode, "maxWidth": 320, "maxHeight": 240})
                raw, size = png(image["data"])
                assert size[0] <= 320 and size[1] <= 240
                (root / (mode + ".png")).write_bytes(raw)
            image = call("canvas.render", cp)
            (root / "canvas.png").write_bytes(png(image["data"])[0])
            initialized = request("mcp", {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "smoke", "version": "1"}}})
            assert "result" in initialized
            result = request("mcp", {"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {"name": "screen_render", "arguments": {"screenId": screen_id}}})["result"]
            assert result["content"][0]["type"] == "image"
            png(result["content"][0]["data"])
            assert call("model.state") == before
            report["checks"].append("Bounded PNG previews and native MCP image; selection/history/revision unchanged")
            before_presence = call("model.state")
            reported = request("mcp", {"jsonrpc": "2.0", "id": 32, "method": "tools/call", "params": {"name": "agent_presence", "arguments": {"state": "DONE", "summary": "Synthetic verification finished", "percent": 100}}})["result"]
            assert not reported.get("isError", False)
            assert call("agent.presence.get")[0]["signal"]["state"] == "DONE"
            assert call("model.state") == before_presence
            report["checks"].append("Native MCP agent presence and unchanged scene/selection/history")
            manifests = []
            for name, params in [("export.mask.png", {"screenId": screen_id}), ("export.spec.xlsx", {"sceneId": sid}),
                                 ("export.afterEffects", cp), ("export.resolume", cp), ("export.novaLct", {"screenId": screen_id})]:
                manifest = call(name, params)
                for f in manifest["files"]:
                    path = Path(f["path"]).resolve()
                    assert path.is_relative_to(root / "exports")
                    assert hashlib.sha256(path.read_bytes()).hexdigest() == f["sha256"]
                manifests.append(manifest)
            report["exports"] = manifests
            report["checks"].append("Real PNG/XLSX/After Effects/Resolume/NovaLCT files and SHA256 manifests")
            move = {"sceneId": sid, "screenId": screen_id, "posXMm": 123, "posYMm": 456}
            stale = revision
            call("screen.move", move)
            assert request("ops/screen.move", {"params": move, "baseRevision": stale}, 409)["error"]["code"] == "revision_conflict"
            call("model.undo", {"count": 1})
            assert call("screen.get", {"screenId": screen_id})["summary"]["posXMm"] == screen["posXMm"]
            request("ops/screen.move", {"params": {"sceneId": sid, "screenId": screen_id}}, 400)
            request("ops/export.mask.png", {"params": {"screenId": screen_id, "path": "../outside.png"}}, 400)
            request("capabilities", status=401, extra={"Authorization": "Bearer incorrect"})
            request("capabilities", status=403, extra={"Origin": "https://example.invalid"})
            request("capabilities", status=403, extra={"Host": "example.invalid"})
            report["checks"].append("Undo, revision conflict, strict parameters, output path rejection, token/Origin/Host protection")
            rigging_before = call("model.state")
            rigging_image = call("screen.rigging.render", {"screenId": screen_id, "maxWidth": 320, "maxHeight": 240})
            raw, size = png(rigging_image["data"])
            assert size[0] <= 320 and size[1] <= 240
            (root / "native-rigging.png").write_bytes(raw)
            rigging_mcp = request("mcp", {"jsonrpc": "2.0", "id": 81, "method": "tools/call", "params": {"name": "screen_rigging_render", "arguments": {"screenId": screen_id}}})["result"]
            assert rigging_mcp["content"][0]["type"] == "image"
            report["riggingExports"] = []
            for fmt in ("PNG", "JPG", "WEBP", "PDF"):
                manifest = call("export.rigging", {"screenId": screen_id, "format": fmt, "allowWarnings": True, "maxWidth": 640, "maxHeight": 480})
                for entry in manifest["files"]:
                    assert hashlib.sha256(Path(entry["path"]).read_bytes()).hexdigest() == entry["sha256"]
                report["riggingExports"].append(manifest)
            assert call("model.state") == rigging_before
            report["checks"].append("Native rigging diagram via HTTP/MCP, four real export formats, warning manifests and unchanged scene/selection/history")
            library_before = call("library.entries", {"category": "equipment"})["total"]
            lib_preset = call("library.equipment.create", {"fields": {"name": "API editable preset", "mode": "SIGNAL", "category": "SERVER", "cards": [{"name": "SDI outputs", "kind": "OUTPUT", "ports": [{"connectorType": "SDI", "direction": "OUT", "count": 4}]}]}})["record"]
            card_id = lib_preset["cards"][0]["id"]
            call("library.equipment.update", {"id": lib_preset["id"], "fields": {"defaultCardTemplateIds": [card_id, card_id], "physical": {"widthMm": 440, "heightMm": 88, "depthMm": 500}}})
            lib_copy = call("library.equipment.duplicate", {"id": lib_preset["id"], "name": "API editable copy"})["record"]
            assert lib_copy["cards"][0]["id"] != card_id
            assert lib_copy["defaultCardTemplateIds"] == [lib_copy["cards"][0]["id"]] * 2
            read_lib = call("library.entries", {"category": "equipment", "id": lib_copy["id"]})["records"][0]
            assert read_lib == lib_copy
            for record in (lib_preset, lib_copy):
                call("library.equipment.delete", {"id": record["id"]})
            assert call("library.entries", {"category": "equipment"})["total"] == library_before
            report["checks"].append("Typed personal library writes, cards/sockets, assembly loadout, physical dimensions and independent copy through HTTP")
            incoming_library = root / "incoming-library.json"
            incoming_library.write_text(json.dumps({"kind": "CABINET", "items": [{"name": "API imported cabinet", "widthMm": 600, "heightMm": 500}]}), encoding="utf-8")
            lib_preview = call("library.import.preview", {"path": str(incoming_library)})
            lib_imported = call("library.import", {"path": str(incoming_library), "sha256": lib_preview["sha256"]})
            assert len(lib_imported["changes"]) == 1
            lib_export = call("export.library.json", {"category": "cabinets"})
            assert json.loads(Path(lib_export["files"][0]["path"]).read_text(encoding="utf-8"))["kind"] == "CABINET"
            excel_template = call("export.library.xlsxTemplate")
            assert Path(excel_template["files"][0]["path"]).read_bytes()[:2] == b"PK"
            call("library.cabinets.delete", {"id": lib_imported["changes"][0]["id"]})
            report["checks"].append("Library import preview/hash/apply, native JSON export and actual XLSX template")
            legacy_file = root / "legacy-library.json"
            legacy_file.write_text(json.dumps({"controllerTypes": [{"id": "foreign-controller", "name": "Legacy smoke", "portCount": 16, "portBandwidthMbps": 2500, "inputPortCount": 2, "physical": {"widthMm": 482, "heightMm": 88, "depthMm": 400}}]}), encoding="utf-8")
            legacy_preview = call("library.import.preview", {"path": str(legacy_file)})
            assert not legacy_preview["warnings"] and len(legacy_preview["changes"]) == 1
            legacy_imported = call("library.import", {"path": str(legacy_file), "sha256": legacy_preview["sha256"]})
            legacy_id = legacy_imported["changes"][0]["id"]
            legacy_record = call("library.equipment.preview", {"id": legacy_id})["record"]
            assert legacy_record["category"] == "CONTROLLER" and legacy_record["portCount"] == 16
            assert legacy_record["physical"]["widthMm"] == 482 and legacy_id != "foreign-controller"
            call("library.equipment.delete", {"id": legacy_id})
            report["checks"].append("Legacy controller bundle converts to personal equipment with independent ids and preserved planner dimensions")
            portable = call("export.project.json", {"projectId": project["id"]})
            portable_path = portable["files"][0]["path"]
            portable_preview = call("project.import.preview", {"path": portable_path})
            imported_project = call("project.import", {"path": portable_path, "sha256": portable_preview["sha256"], "name": "Portable independent project"})
            assert imported_project["id"] != project["id"]
            archived_project = call("project.archive", {"projectId": imported_project["id"]})
            archive_path = archived_project["archive"]["files"][0]["path"]
            archive_preview = call("project.import.preview", {"path": archive_path})
            restored_project = call("project.archive.restore", {"path": archive_path, "sha256": archive_preview["sha256"]})
            assert restored_project["id"] == imported_project["id"]
            assert call("scene.get", {"sceneId": sid})["current"]
            call("project.delete", {"projectId": restored_project["id"]})
            report["checks"].append("Portable project export/independent import and durable archive/restore with original selection retained")
            stage_frame = call("stage3d.create", {"sceneId": sid, "name": "Native API frame"})
            frame_params = {"sceneId": sid, "layoutId": stage_frame["layout"]["id"], "width": 640, "height": 360, "content": False}
            image3d = call("stage3d.render", frame_params)
            assert png(image3d["data"])[1] == (640, 360)
            (root / "native-stage3d.png").write_bytes(png(image3d["data"])[0])
            mcp3d = request("mcp", {"jsonrpc": "2.0", "id": 70, "method": "tools/call", "params": {"name": "stage3d_render", "arguments": frame_params}})["result"]
            assert mcp3d["content"][0]["type"] == "image"
            report["stage3dExport"] = call("export.stage3d.png", frame_params)
            report["checks"].append("Real native OpenGL offscreen 3D image via HTTP/MCP and PNG export without live windows")
            template_fields = {"name": "API content requirements", "variables": [{"name": "codec", "value": "Hap Alpha"}], "blocks": [{"type": "HEADING", "title": "{project} / {scene}", "level": 1}, {"type": "TEXT", "text": "Codec: {codec}"}, {"type": "TABLE", "source": "SCREENS"}, {"type": "IMAGE", "image": "MASK", "source": "SCREENS"}, {"type": "IMAGE", "image": "PREVIEW_3D", "previewContent": False, "previewWidthPx": 640}]}
            templates = call("tz.templates.get")
            saved_templates = call("tz.template.create", {"expectedHash": templates["hash"], "fields": template_fields})
            template_id = next(t["id"] for t in saved_templates["personal"] if t["name"] == template_fields["name"])
            tz_params = {"sceneId": sid, "templateId": template_id, "layoutId": frame_params["layoutId"]}
            tz_document = call("tz.preview", tz_params)
            assert tz_document["warnings"] == [] and "Hap Alpha" in json.dumps(tz_document)
            tz_manifests = []
            for fmt in ("DOCX", "PDF"):
                manifest = call("export.tz", dict(tz_params, format=fmt))
                assert manifest["warnings"] == []
                for f in manifest["files"]:
                    assert hashlib.sha256(Path(f["path"]).read_bytes()).hexdigest() == f["sha256"]
                tz_manifests.append(manifest)
            report["tzExports"] = tz_manifests
            call("tz.template.delete", {"templateId": template_id, "expectedHash": call("tz.templates.get")["hash"]})
            call("model.undo")
            assert call("stage3d.list", {"sceneId": sid}) == []
            report["checks"].append("Persistent template library, variables/tables/masks/native 3D illustration and real DOCX/PDF through HTTP")
            memory = call("agent.preferences.get")
            assert call("agent.preferences.delete", {"ruleId": "signal.layout", "memoryRevision": memory["memoryRevision"]})["rules"] == []
            report["ok"] = True
        finally:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
            (root / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"ok": report["ok"], "directory": str(root), "checks": len(report["checks"]), "operations": report["operations"]}))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True)
    parser.add_argument("--java", default="java")
    parser.add_argument("--output", required=True)
    parser.add_argument("--test-classpath", help="Optional test support classes (in-memory Preferences for restricted runners)")
    run(parser.parse_args())
