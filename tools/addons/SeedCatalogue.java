import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/** Prepare a new portable installation using the same validated import as UI/API; never replace an existing store. */
public final class SeedCatalogue {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Usage: <import-params.json> <new-addon-data-dir> <profile-name>");
        Path directory = Path.of(args[1]).toAbsolutePath().normalize();
        if (Files.exists(directory.resolve("equipment-state.json")))
            throw new IllegalArgumentException("An equipment store already exists; use the application's normal import");
        Map<String,Object> params = new ObjectMapper().readValue(Path.of(args[0]).toFile(), new TypeReference<>() { });
        params.put("profileId", args[2]);
        params.put("mutationId", UUID.randomUUID().toString());
        Map<String,Object> result = new EquipmentService(directory).call("equipment.catalog.import", params);
        System.out.println("Imported catalogue: " + result.get("itemCount") + " rows; no drafts or reservations created");
    }
}
