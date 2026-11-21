import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.equipment.importer.EquipmentWorkbookReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Uses the same workbook reader as the addon UI; emits parameters for equipment.catalog.import. */
public final class PrepareCatalogueImport {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Usage: <input.xlsx> <profileId> <params.json>");
        Path destination=Path.of(args[2]).toAbsolutePath();
        Map<String,Object> params=EquipmentWorkbookReader.read(Path.of(args[0]), args[1]);
        Files.createDirectories(destination.getParent());
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(destination.toFile(),params);
        System.out.println("Catalogue import parameters: "+destination);
        System.out.println("Rows: "+((List<?>)params.get("rows")).size());
    }
}
