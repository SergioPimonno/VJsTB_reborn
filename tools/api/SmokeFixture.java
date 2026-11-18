import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.PowerConnectorType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;

/** Synthetic library only. Projects, screens, wiring and exports are created by the API smoke client. */
class SmokeFixture {
    public static void main(String[] args) {
        AppModel model = new AppModel(new WorkspaceStore(Path.of(args[0]).toFile()));
        CabinetType cabinet = new CabinetType();
        cabinet.setName("Smoke 500");
        cabinet.setWidthMm(500); cabinet.setHeightMm(500);
        cabinet.setResolutionWidth(128); cabinet.setResolutionHeight(128);
        cabinet.setPowerConsumptionW(150);
        cabinet.setPowerConnectorType(PowerConnectorType.POWERCON);
        model.addCabinetType(cabinet);
        CabinetType module = new CabinetType();
        module.setName("API module 250"); module.setWidthMm(250); module.setHeightMm(250);
        module.setResolutionWidth(64); module.setResolutionHeight(64); module.setReceiverCardSeparate(true);
        model.addCabinetType(module);
        var card = new com.vjstb.ledscheme.model.ReceiverCardType();
        card.setName("API card8"); card.setModuleOutputs(8); model.addReceiverCardType(card);
        var psu = new com.vjstb.ledscheme.model.PowerSupplyType();
        psu.setName("API supply8"); psu.setOutputs(8); psu.setCardOutput(true); model.addPowerSupplyType(psu);
        var sending = new com.vjstb.ledscheme.model.SchemaCard("API two-port card", List.of(
                new com.vjstb.ledscheme.model.CardPort("Ethernet", com.vjstb.ledscheme.model.PortDirection.OUT, 2)));
        var modularController = model.addControllerPreset("API controller cards", "Test", 0, 1000, 1, false, List.of(sending));
        modularController.setMaxOutputCards(2);
        var lens = new com.vjstb.ledscheme.model.SchemaCard("API lens", List.of());
        var projector = model.addEquipmentPreset(com.vjstb.ledscheme.model.SchemaMode.SIGNAL,
                com.vjstb.ledscheme.model.SchemaNodeType.CUSTOM, "API projector", "Test", List.of(lens));
        projector.setCustomCategoryLabel(com.vjstb.ledscheme.model.SurfaceProjector.LIBRARY_CATEGORY);
        var roomCase = new com.vjstb.ledscheme.model.CaseType();
        roomCase.setName("API rack case"); roomCase.setWidthMm(600); roomCase.setLengthMm(700);
        roomCase.setHeightMm(300); roomCase.setWeightKg(10);
        var physical = new com.vjstb.ledscheme.model.PhysicalSpec(); physical.setRackUnits(4); physical.setDepthMm(500.0);
        roomCase.setPhysical(physical); model.addCaseType(roomCase);
        var rack = new com.vjstb.ledscheme.model.RoomEquipmentType(); rack.setName("API rack unit");
        physical = new com.vjstb.ledscheme.model.PhysicalSpec(); physical.setFormFactor(com.vjstb.ledscheme.model.PhysicalSpec.FormFactor.RACK);
        physical.setRackUnits(2); physical.setDepthMm(400.0); physical.setWeightKg(12.0); physical.setPowerW(200.0); physical.setWidthTwelfths(12);
        rack.setPhysical(physical); model.addRoomEquipmentType(rack);
        var freight = new com.vjstb.ledscheme.model.CaseType(); freight.setName("API freight case");
        freight.setLengthMm(800); freight.setWidthMm(400); freight.setHeightMm(400); freight.setWeightKg(10);
        freight.setMaxStackCount(3); freight.setClearanceMm(50); model.addCaseType(freight);
        var van = new com.vjstb.ledscheme.model.VehicleType(); van.setName("API van");
        van.setCargoLengthMm(3000); van.setCargoWidthMm(2000); van.setCargoHeightMm(2000); van.setPayloadKg(1000); model.addVehicleType(van);
        model.addControllerPreset("Smoke four-port", "Test", 4, 1000, 1, false, List.of());
        System.exit(0);
    }
}
