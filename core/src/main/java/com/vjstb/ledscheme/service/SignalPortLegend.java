package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import java.util.*;

/** Explicit converter legend addresses. SchemaEdge addresses groups, not individual ports;
 * consequently topology alone must never generate a channel mapping. */
public final class SignalPortLegend {
    private SignalPortLegend() { }

    public record Source(String controllerId, String groupId, int port, boolean backup) { }
    public record Input(Source source, String label) { }
    public record Output(String edgeId, String nodeId, String groupId, int port, String label,
                         CardTarget card, int cardPort) {
        @Override public String toString() { return label; }
        public SignalPortMapping mapping(Source source) {
            return new SignalPortMapping(source.controllerId(), source.groupId(), source.port(), source.backup(),
                    edgeId, nodeId, groupId, port);
        }
    }
    public record CardKey(String controllerId, String sourceCardId) {
        public boolean matches(SignalCardMapping m) {
            return Objects.equals(controllerId, m.controllerId()) && Objects.equals(sourceCardId, m.sourceCardId());
        }
    }

    public record CardTarget(String edgeId, String nodeId, String cardId, String label, String name) {
        @Override public String toString() { return label; }
        public boolean matches(SignalCardMapping m) {
            return Objects.equals(edgeId, m.upstreamEdgeId()) && Objects.equals(nodeId, m.converterNodeId())
                    && Objects.equals(cardId, m.converterCardId());
        }
        public SignalCardMapping mapping(CardKey key, List<SignalCardMapping.Direct> direct) {
            return new SignalCardMapping(key.controllerId(), key.sourceCardId(), edgeId, nodeId, cardId, direct);
        }
    }

    public record CardRow(CardKey key, String label, List<CardTarget> choices) { }
    public record CardPlan(List<CardRow> rows, Map<Source, CardKey> owners, List<SignalPortMapping> effective,
                           Set<Source> unavailable, Set<CardKey> invalidCards, List<SignalFiberLegend.Row> fibers,
                           Map<Source, SignalFiberLegend.Row> bySource, Set<SignalFiberLegend.Row> conflicts) {
        public boolean valid() { return unavailable.isEmpty() && invalidCards.isEmpty() && conflicts.isEmpty(); }
    }

    public static SignalCardMapping.Direct direct(Source src) {
        return new SignalCardMapping.Direct(src.groupId(), src.port(), src.backup());
    }

    /** Expand only at an edit or a legend refresh. Keep actual card IDs, never the displayed
     * number or the index among just the sending cards. Unused cards can be assigned in advance. */
    public static CardPlan cardPlan(AppModel model, Scene scene, String sheetId,
                                    List<SignalCardMapping> cards, List<SignalPortMapping> overrides) {
        return cardPlan(new Routes(model, scene, sheetId), cards, overrides);
    }

    static CardPlan cardPlan(Routes index, List<SignalCardMapping> cards, List<SignalPortMapping> overrides) {
        var rows = new LinkedHashMap<CardKey, CardRow>();
        var owners = new HashMap<Source, CardKey>();
        var effective = new ArrayList<>(overrides);
        var explicit = new HashSet<Source>();
        var unavailable = new HashSet<Source>();
        var invalid = new HashSet<CardKey>();
        var fibers = new ArrayList<SignalFiberLegend.Row>();
        var bySource = new HashMap<Source, SignalFiberLegend.Row>();
        var usedDefaults = new HashSet<SignalFiberLegend.Row>();
        for (var m : overrides) if (m != null) explicit.add(source(m));
        if (index.paths == null) index.paths = collectPaths(index);
        var rules = new LinkedHashMap<CardKey, SignalCardMapping>();
        for (var m : cards) {
            if (m == null) continue;
            var key = new CardKey(m.controllerId(), m.sourceCardId());
            if (rules.put(key, m) != null) invalid.add(key);
        }
        for (Screen screen : index.scene.getScreens()) for (ControllerInstance ci : screen.getControllers()) {
            List<Output> outputs = index.outputsOf(ci.getId());
            var optical = index.optics(ci);
            for (int pool = 0; pool < ci.ethernetPoolCount(); pool++) {
                SchemaCard card = ci.sendingCardAt(pool);
                var key = new CardKey(ci.getId(), card == null ? null : card.getId());
                int count = ci.ethernetPortCountInPool(pool);
                if (count < 1) continue;
                // Use the same numbering as the Ethernet picker. Base and input cards have no pool.
                String name = ci.getLabel() + (card == null ? "" : " / "
                        + UiText.get("portLegend", "card", pool + 1)) + "  ·  P1–" + count;
                var targets = optical.targets(key);
                if (rows.putIfAbsent(key, new CardRow(key, name, targets)) != null) continue;
                var rule = rules.get(key);
                if (rule != null && rule.upstreamEdgeId() != null && targets.stream().noneMatch(t -> t.matches(rule)))
                    invalid.add(key);
                var blocks = optical.rows(ci, pool, key, rule);
                fibers.addAll(blocks);
                for (Address a : index.addressesOf(ci)) {
                    if (a.pool() != pool) continue;
                    var row = blocks.stream().filter(r -> !r.missing() && a.poolPort() >= r.block().first()
                            && a.poolPort() < r.block().first() + r.block().count()).findFirst().orElse(null);
                    for (boolean backup : new boolean[]{false, true}) {
                        var src = new Source(ci.getId(), a.groupId(), a.port(), backup);
                        owners.put(src, key);
                        if (row != null) bySource.put(src, row);
                        if (rule == null || !index.active.contains(src) || explicit.contains(src)
                                || rule.direct().contains(direct(src))) continue;
                        // A real direct connection on the diagram takes precedence over a card default.
                        if (index.downstream(src).stream().anyMatch(Downstream::direct)) continue;
                        var f = row == null ? null : row.selected();
                        if (f == null ? rule.upstreamEdgeId() == null : f.direct()) continue;
                        if (row != null && f == null) usedDefaults.add(row);
                        int target = f == null ? a.poolPort() : f.targetFirst() + a.poolPort() - f.block().first();
                        var match = outputs.stream().filter(o -> o.cardPort() == target && (f == null
                                ? o.card().matches(rule) : Objects.equals(o.edgeId(), f.upstreamEdgeId())
                                && Objects.equals(o.nodeId(), f.converterNodeId())
                                && Objects.equals(o.card().cardId(), f.converterCardId()))).toList();
                        if (match.size() != 1 || f == null && invalid.contains(key)) unavailable.add(src);
                        else effective.add(match.getFirst().mapping(src));
                    }
                }
            }
        }
        for (var key : rules.keySet()) if (!rows.containsKey(key)) {
            rows.put(key, new CardRow(key, UiText.get("portLegend", "missingCard"), List.of()));
            SignalFiberLegend.addMissing(fibers, key, rules.get(key).fibers());
            invalid.add(key);
        }
        var conflicts = SignalFiberLegend.conflicts(fibers, usedDefaults);
        if (!conflicts.isEmpty()) effective.removeIf(m -> {
            if (m == null || explicit.contains(source(m)) || !conflicts.contains(bySource.get(source(m)))) return false;
            unavailable.add(source(m));
            return true;
        });
        return new CardPlan(List.copyOf(rows.values()), Map.copyOf(owners), Collections.unmodifiableList(effective),
                Set.copyOf(unavailable), Set.copyOf(invalid), List.copyOf(fibers), Map.copyOf(bySource), Set.copyOf(conflicts));
    }

    private record Address(String groupId, int port, int pool, int poolPort, String groupLabel) {
        // Keep the number visible even when a long card or connection name is clipped.
        String choiceLabel(String device) {
            return "P" + port + " · " + device + (groupLabel.isEmpty() ? "" : " / " + groupLabel);
        }
    }

    /** A reviewable draft, persisted using the existing per-port contract. No extra capacity,
     * optical alias, downstream role or device setting is created by a block declaration. */
    public record BlockAssignment(String from, String to, int assigned, List<SignalPortMapping> mappings) { }

    public static BlockAssignment opticalBlock(AppModel model, Scene scene, String sheetId,
                                               SignalPortMapping seed, List<SignalPortMapping> draft) {
        Routes index = new Routes(model, scene, sheetId);
        if (seed == null || !valid(index, seed, List.of(seed))) throw blockError("blockSelection");
        Source source = source(seed);
        List<Input> active = inputs(model, scene);
        if (active.stream().noneMatch(i -> i.source().equals(source))) throw blockError("blockSelection");
        List<SchemaNode> nodes = model.schemaNodesOfSheet(scene, sheetId);
        SchemaNode converter = uniqueNode(nodes, seed.converterNodeId());
        List<SchemaEdge> edges = model.schemaEdgesOfSheet(scene, sheetId).stream()
                .filter(e -> Objects.equals(e.getId(), seed.upstreamEdgeId())).toList();
        if (edges.size() != 1) throw blockError("blockSocket");
        SchemaEdge edge = edges.get(0);
        SchemaNode from = uniqueNode(nodes, edge.getFromNodeId()), to = uniqueNode(nodes, edge.getToNodeId());
        // A group of two/four Fiber sockets does not identify which physical OPT was selected.
        // Socket names, labels, list order and wireCount never supply the missing identity.
        if (!singleFiber(model, from, edge.getFromPortId()) || !singleFiber(model, to, edge.getToPortId())
                || edge.getWireCount() != null && edge.getWireCount() != 1) throw blockError("blockSocket");
        ControllerInstance ci = scene.getScreens().stream().flatMap(s -> s.getControllers().stream())
                .filter(c -> Objects.equals(c.getId(), source.controllerId())).findFirst().orElseThrow();
        ControllerInstance outputs = new ControllerInstance(); outputs.setCards(converter.getCards());
        List<Address> sourceAddresses = addresses(ci), targetAddresses = addresses(outputs);
        Address start = uniqueAddress(sourceAddresses, source.groupId(), source.port());
        Address target = uniqueAddress(targetAddresses, seed.converterPortGroupId(), seed.converterPort());
        if (start == null || target == null) throw blockError("blockSelection");
        var a = OpticalPortGroups.containing(ci.ethernetPortCountInPool(start.pool()), start.poolPort());
        var b = OpticalPortGroups.containing(outputs.ethernetPortCountInPool(target.pool()), target.poolPort());
        if (a == null || b == null || a.size() != b.size()
                || start.poolPort() - a.first() != target.poolPort() - b.first()) throw blockError("blockSize");
        List<SignalPortMapping> result = new ArrayList<>(draft);
        int assigned = 0;
        for (Input input : active) {
            Source s = input.source();
            if (!Objects.equals(s.controllerId(), source.controllerId()) || s.backup() != source.backup()) continue;
            Address address = uniqueAddress(sourceAddresses, s.groupId(), s.port());
            if (address == null || address.pool() != start.pool() || !a.contains(address.poolPort())) continue;
            int destination = b.first() + address.poolPort() - a.first();
            List<Address> targets = targetAddresses.stream()
                    .filter(t -> t.pool() == target.pool() && t.poolPort() == destination).toList();
            if (targets.size() != 1) throw blockError("blockSize");
            Address dest = targets.get(0);
            // Explicit screen routes always win, including direct paths inside the same block.
            if (index.downstream(s).stream().anyMatch(r -> r.direct()
                    || !r.nodeId().equals(converter.getId())
                    || r.groupId() != null && !r.groupId().equals(dest.groupId()))) continue;
            SignalPortMapping mapping = new SignalPortMapping(s.controllerId(), s.groupId(), s.port(), s.backup(),
                    seed.upstreamEdgeId(), converter.getId(), dest.groupId(), dest.port());
            List<SignalPortMapping> existing = result.stream().filter(Objects::nonNull)
                    .filter(m -> source(m).equals(s)).toList();
            if (existing.size() > 1 || !existing.isEmpty() && !existing.get(0).equals(mapping))
                throw blockError("blockConflict");
            if (existing.isEmpty()) result.add(mapping);
            assigned++;
        }
        if (assigned == 0 || result.stream().anyMatch(m -> !valid(index, m, result)))
            throw blockError("blockConflict");
        return new BlockAssignment(ci.getLabel() + " / " + UiText.get("portLegend", "card", start.pool() + 1)
                + " P" + a.first() + "–" + a.last(),
                converter.getLabel() + " / " + UiText.get("portLegend", "card", target.pool() + 1)
                        + " P" + b.first() + "–" + b.last(), assigned, List.copyOf(result));
    }

    private static Address uniqueAddress(List<Address> addresses, String group, int port) {
        List<Address> found = addresses.stream().filter(a -> Objects.equals(a.groupId(), group) && a.port() == port).toList();
        return found.size() == 1 ? found.get(0) : null;
    }

    private static boolean singleFiber(AppModel model, SchemaNode node, String id) {
        if (node == null || id == null || countGroup(node, id) != 1) return false;
        CardPort port = node.getCards().stream().flatMap(c -> c.getPorts().stream())
                .filter(p -> id.equals(p.getId())).findFirst().orElseThrow();
        // Canonical interface from AppModel's built-in catalog. Unknown connector types remain manual.
        String type = Objects.toString(port.getConnectorType(), "").toLowerCase(Locale.ROOT);
        return port.getCount() == 1 && (type.equals("fiber") || type.startsWith("fiber "))
                && model.edgeSourceRole(node, id) == InterfaceRole.LED_DATA;
    }

    private static IllegalArgumentException blockError(String key) {
        return new IllegalArgumentException(UiText.get("portLegend", key));
    }

    /** Role of this converter's downstream paths, independent of upstream optical aliases.
     * An upstream-only legacy drawing cannot prove a downstream role. */
    public static String converterMode(AppModel model, Scene scene, SchemaNode node) {
        if (scene == null || node == null || node.getType() != SchemaNodeType.CONVERTER) return null;
        return new Routes(model, scene, node.getSheetId()).converterModes().get(node.getId());
    }

    /** One evaluation of one sheet. Never retain this object across edits: it borrows
     * live model data. Only the resulting immutable labels may survive a repaint. */
    static final class Routes {
        private final AppModel model;
        private final Scene scene;
        private final String sheetId;
        private final Map<ControllerInstance, List<Address>> addressesByController = new IdentityHashMap<>();
        private final Map<String, List<Output>> byController = new HashMap<>();
        private final Map<String, SignalFiberLegend> optics = new HashMap<>();
        private final Set<Source> active = new LinkedHashSet<>();
        private Map<Source, List<Downstream>> paths;

        Routes(AppModel model, Scene scene, String sheetId) {
            this.model = model;
            this.scene = scene;
            this.sheetId = sheetId;
        }

        List<Address> addressesOf(ControllerInstance ci) {
            return addressesByController.computeIfAbsent(ci, SignalPortLegend::addresses);
        }

        private Source chainSource(SignalChain chain, boolean backup) {
            Integer port = backup ? chain.getBackupPortNumber() : chain.getPortNumber();
            ControllerInstance ci = port == null ? null : model.controllerForPortInScene(scene, port);
            Source src = ci == null ? null : source(ci, port - model.portOffsetOf(scene, ci), backup);
            if (src != null) active.add(src);
            return src;
        }

        private List<Downstream> downstream(Source src) {
            if (paths == null) paths = collectPaths(this);
            return paths.getOrDefault(src, List.of());
        }

        private CardPlan resolved;

        CardPlan resolve(SchemaSheet sheet) {
            if (resolved == null) {
                resolved = sheet.getSignalCardMappings().isEmpty()
                        ? new CardPlan(List.of(), Map.of(), sheet.getSignalPortMappings(), Set.of(), Set.of(),
                                List.of(), Map.of(), Set.of())
                        : cardPlan(this, sheet.getSignalCardMappings(), sheet.getSignalPortMappings());
            }
            return resolved;
        }

        private List<Output> outputsOf(String controllerId) {
            return byController.computeIfAbsent(controllerId, id -> outputs(model, scene, sheetId, id));
        }

        private SignalFiberLegend optics(ControllerInstance ci) {
            return optics.computeIfAbsent(ci.getId(), id -> new SignalFiberLegend(model, scene, sheetId, ci,
                    outputsOf(id).stream().map(Output::card).distinct().toList()));
        }

        private List<Output> choices(Source src) {
            List<Downstream> routes = downstream(src);
            ControllerInstance ci = scene.getScreens().stream().flatMap(s -> s.getControllers().stream())
                    .filter(c -> Objects.equals(src.controllerId(), c.getId())).findFirst().orElse(null);
            if (ci == null) return List.of();
            var address = addressesOf(ci).stream().filter(a -> Objects.equals(a.groupId(), src.groupId())
                    && a.port() == src.port()).findFirst().orElse(null);
            if (address == null) return List.of();
            var card = ci.sendingCardAt(address.pool());
            var allowed = optics(ci).targets(new CardKey(ci.getId(), card == null ? null : card.getId()));
            return outputsOf(src.controllerId())
                    .stream().filter(o -> allowed.contains(o.card()) && routes.stream().allMatch(r -> !r.direct()
                            && r.nodeId().equals(o.nodeId())
                            && (r.groupId() == null || r.groupId().equals(o.groupId())))).toList();
        }

        Map<String, String> converterModes() {
            Map<String, Integer> roles = new HashMap<>();
            for (SignalChain chain : scene.getSignalChains()) for (boolean backup : new boolean[]{false, true}) {
                var port = backup ? chain.getBackupRoutedPort() : chain.getRoutedPort();
                if (port != null && Objects.equals(sheetId, port.sheetId()) && OpticalRouting.valid(model, scene, port)
                        && OpticalRouting.allowsEndpoint(model, scene, port, chain.getCabinetInstanceIds(), backup))
                    roles.merge(port.converterNodeId(), backup ? 2 : 1, (a, b) -> a | b);
            }
            if (paths == null) paths = collectPaths(this);
            for (var entry : paths.entrySet()) {
                Source src = entry.getKey();
                // choices intersects ALL downstream constraints, including direct paths,
                // with real upstream links. An upstream-only alias never implies a role.
                if (entry.getValue().stream().anyMatch(Downstream::direct)) continue;
                List<Output> candidates = choices(src);
                if (!candidates.isEmpty())
                    roles.merge(candidates.get(0).nodeId(), src.backup() ? 2 : 1, (a, b) -> a | b);
            }
            SchemaSheet sheet = model.schemaSheetById(scene, sheetId);
            if (sheet != null && sheet.isConverterPortLegend()) {
                List<SignalPortMapping> effective = resolve(sheet).effective();
                for (SignalPortMapping mapping : effective) {
                    if (mapping != null && active.contains(source(mapping))
                            && valid(this, mapping, effective))
                        roles.merge(mapping.converterNodeId(), mapping.backup() ? 2 : 1, (a, b) -> a | b);
                }
            }
            Map<String, String> result = new HashMap<>();
            roles.forEach((id, mask) -> {
                if (mask == 1 || mask == 2) result.put(id, mask == 1 ? "Main" : "Backup");
            });
            return Map.copyOf(result);
        }
    }

    private static List<Address> addresses(ControllerInstance controller) {
        List<Address> result = new ArrayList<>();
        int raw = 0;
        if (controller.getCards().isEmpty()) {
            for (int p = 1; p <= controller.getPortCount(); p++) result.add(new Address(null, p, 0, p, ""));
            return result;
        }
        for (SchemaCard card : controller.getCards()) {
            int groupIndex = 0;
            for (CardPort group : card.getPorts()) {
                groupIndex++;
                if (group.getDirection() == PortDirection.IN) continue;
                for (int p = 1; p <= group.getCount(); p++) {
                    int[] pool = controller.ethernetPoolLocalPort(++raw);
                    if (pool != null) result.add(new Address(group.getId(), p, pool[0], pool[1],
                            UiText.get("portLegend", "group", pool[0] + 1, groupIndex, group.getConnectorType())));
                }
            }
        }
        return result;
    }

    public static Source source(ControllerInstance controller, int controllerLocal, boolean backup) {
        int[] pool = controller.ethernetPoolLocalPort(controllerLocal);
        if (pool == null) return null;
        if (controller.getCards().isEmpty()) return new Source(controller.getId(), null, controllerLocal, backup);
        // Ethernet validity is owned by ControllerInstance. Raw numbering includes
        // every non-input group (also Fiber); no localized labels are needed here.
        int local = controllerLocal;
        for (SchemaCard card : controller.getCards()) for (CardPort group : card.getPorts()) {
            if (group.getDirection() == PortDirection.IN) continue;
            if (local <= group.getCount()) return new Source(controller.getId(), group.getId(), local, backup);
            local -= group.getCount();
        }
        return null;
    }

    public static Source source(SignalPortMapping mapping) {
        return new Source(mapping.controllerId(), mapping.sourcePortGroupId(), mapping.sourcePort(), mapping.backup());
    }

    public static List<Input> inputs(AppModel model, Scene scene) {
        Map<Source, Input> inputs = new LinkedHashMap<>();
        Routes index = new Routes(model, scene, null);
        for (SignalChain chain : scene.getSignalChains()) {
            for (boolean backup : new boolean[]{false, true}) {
                Integer port = backup ? chain.getBackupPortNumber() : chain.getPortNumber();
                ControllerInstance ci = port == null ? null : model.controllerForPortInScene(scene, port);
                if (ci == null) continue;
                Source source = source(ci, port - model.portOffsetOf(scene, ci), backup);
                if (source == null) continue;
                Address address = index.addressesOf(ci).stream().filter(a -> Objects.equals(a.groupId(), source.groupId())
                        && a.port() == source.port()).findFirst().orElseThrow();
                inputs.putIfAbsent(source, new Input(source, address.choiceLabel(ci.getLabel())));
            }
        }
        return List.copyOf(inputs.values());
    }

    /** Names in the picker only. A drawn connection to a whole screen helps distinguish
     * identical converters, but never selects a port or modifies a device label. */
    private static Map<String,String> converterNames(Scene scene, List<SchemaNode> nodes, List<SchemaEdge> edges) {
        Map<String,Integer> counts = new HashMap<>();
        Map<String,String> screens = new HashMap<>(), refs = new HashMap<>();
        for (Screen screen : scene.getScreens()) refs.put(screen.getId(), screen.getName());
        for (var node : nodes) {
            if (node.getType() == SchemaNodeType.CONVERTER) counts.merge(node.getLabel(), 1, Integer::sum);
            if (node.getType() == SchemaNodeType.SCREEN)
                screens.put(node.getId(), refs.getOrDefault(node.getScreenRefId(), node.getLabel()));
        }
        if (counts.values().stream().noneMatch(n -> n > 1)) return Map.of();
        Map<String,Set<String>> attached = new HashMap<>();
        for (var edge : edges) {
            if (edge.getMode() != SchemaMode.SIGNAL) continue;
            boolean forward = screens.containsKey(edge.getToNodeId());
            String screen = screens.get(forward ? edge.getToNodeId() : edge.getFromNodeId());
            if (screen == null || screen.isBlank()) continue;
            String peer = forward ? edge.getFromNodeId() : edge.getToNodeId();
            attached.computeIfAbsent(peer, k -> new LinkedHashSet<>()).add(screen);
        }
        Map<String,String> names = new HashMap<>();
        for (var n : nodes) {
            if (n.getType() != SchemaNodeType.CONVERTER || counts.get(n.getLabel()) < 2) continue;
            var labels = attached.get(n.getId());
            if (labels != null) names.put(n.getId(), n.getLabel() + " → " + String.join(", ", labels));
        }
        return names;
    }

    /** Only actual same-sheet direct controller/converter links are offered. The user chooses
     * an edge and an exact output; multiple edges/cards/groups are never collapsed to a guess. */
    public static List<Output> outputs(AppModel model, Scene scene, String sheetId, String controllerId) {
        List<Output> result = new ArrayList<>();
        List<SchemaNode> nodes = model.schemaNodesOfSheet(scene, sheetId);
        List<SchemaEdge> edges = model.schemaEdgesOfSheet(scene, sheetId);
        var names = converterNames(scene, nodes, edges);
        int connection = 0;
        for (SchemaEdge edge : edges) {
            if (edge.getMode() != SchemaMode.SIGNAL) continue;
            SchemaNode a = uniqueNode(nodes, edge.getFromNodeId());
            SchemaNode b = uniqueNode(nodes, edge.getToNodeId());
            if (a == null || b == null) continue;
            SchemaNode controller = a.getType() == SchemaNodeType.CONTROLLER ? a : b;
            SchemaNode converter = controller == a ? b : a;
            if (controller.getType() != SchemaNodeType.CONTROLLER || converter.getType() != SchemaNodeType.CONVERTER
                    || !Objects.equals(controllerId, controller.getControllerInstanceRefId())) continue;
            // A dangling/incorrect socket is not a physical connection. Legacy node-to-node edges are allowed:
            // the explicit mapping supplies the missing channel declaration, never an inferred optical map.
            String cp = controller == a ? edge.getFromPortId() : edge.getToPortId();
            String vp = converter == a ? edge.getFromPortId() : edge.getToPortId();
            if (!validSocket(controller, cp, false) || !validSocket(converter, vp, true)
                    || edge.getFromCabinetInstanceId() != null || edge.getToCabinetInstanceId() != null
                    || (edge.getWireCount() != null && edge.getWireCount() <= 0)) continue;
            connection++;
            ControllerInstance ports = new ControllerInstance();
            ports.setCards(converter.getCards());
            String link = UiText.get("portLegend", "connection", connection);
            if (edge.getLabel() != null && !edge.getLabel().isBlank()) link += ": " + edge.getLabel();
            String device = names.getOrDefault(converter.getId(), converter.getLabel());
            Map<Integer, CardTarget> targets = new HashMap<>();
            for (int pool = 0; pool < ports.ethernetPoolCount(); pool++) {
                SchemaCard card = ports.sendingCardAt(pool);
                if (card == null) continue;
                String name = device + (ports.ethernetPoolCount() > 1 ? " / "
                        + UiText.get("portLegend", "card", pool + 1) : "");
                targets.put(pool, new CardTarget(edge.getId(), converter.getId(), card.getId(),
                        name + "  ·  P1–" + ports.ethernetPortCountInPool(pool) + "  ·  " + link, name));
            }
            String sockets = cp == null && vp == null ? "" : " [" + socketLabel(controller, cp)
                    + " → " + socketLabel(converter, vp) + "]";
            for (Address address : addresses(ports)) {
                if (address.groupId() == null || countGroup(converter, address.groupId()) != 1) continue;
                String label = address.choiceLabel(device)
                        + " / " + link + sockets;
                result.add(new Output(edge.getId(), converter.getId(), address.groupId(), address.port(), label,
                        targets.get(address.pool()), address.poolPort()));
            }
        }
        return result;
    }

    /** Row-specific choices. Downstream edges can disprove a declaration, but cannot supply
     * individual output numbers or an optical channel map. Keep legacy/manual choices when
     * the screen endpoint does not identify a unique chain and role. */
    public static List<Output> outputs(AppModel model, Scene scene, String sheetId, Source source) {
        if (source == null) return List.of();
        return new Routes(model, scene, sheetId).choices(source);
    }

    private record Endpoint(String unitId, Source source) { }
    private record Downstream(String nodeId, String groupId, boolean direct) { }

    private static Map<Source, List<Downstream>> collectPaths(Routes index) {
        AppModel model = index.model;
        Scene scene = index.scene;
        String sheetId = index.sheetId;
        List<Endpoint> endpoints = new ArrayList<>();
        for (SignalChain chain : scene.getSignalChains()) {
            Source main = index.chainSource(chain, false), backup = index.chainSource(chain, true);
            List<String> units = chain.getCabinetInstanceIds();
            if (units.isEmpty()) continue;
            // Same convention as AppModel.autoPopulateSchema/chainEndpointSocketCabinetIds:
            // Main enters the first unit, Backup enters the last. Edge direction/dashes/labels
            // do not encode the role. In particular a one-unit chain with Backup is ambiguous.
            endpoints.add(new Endpoint(units.get(0), main));
            if (chain.getBackupPortNumber() != null)
                endpoints.add(new Endpoint(units.get(units.size() - 1), backup));
        }
        List<SchemaNode> nodes = model.schemaNodesOfSheet(scene, sheetId);
        List<SchemaEdge> edges = model.schemaEdgesOfSheet(scene, sheetId);
        Map<Source, List<Downstream>> result = new HashMap<>();
        if (index.active.isEmpty() || edges.stream().noneMatch(e ->
                e.getFromCabinetInstanceId() != null || e.getToCabinetInstanceId() != null)) return result;
        Map<String, Integer> counts = new HashMap<>();
        for (Endpoint e : endpoints) counts.merge(e.unitId(), 1, Integer::sum);
        Map<String, Screen> owners = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (Screen screen : scene.getScreens()) {
            for (var unit : ChainUnits.of(screen, model.getWorkspace()).units(ChainUnits.Mode.SIGNAL)) {
                if (!counts.containsKey(unit.id())) continue;
                Screen other = owners.putIfAbsent(unit.id(), screen);
                if (other != null && other != screen) ambiguous.add(unit.id());
            }
        }
        Map<String, List<SchemaEdge>> attachedByUnit = new HashMap<>();
        for (SchemaEdge edge : edges) {
            if (edge.getMode() != SchemaMode.SIGNAL) continue;
            String from = edge.getFromCabinetInstanceId(), to = edge.getToCabinetInstanceId();
            if (from != null) attachedByUnit.computeIfAbsent(from, k -> new ArrayList<>()).add(edge);
            if (to != null && !to.equals(from)) attachedByUnit.computeIfAbsent(to, k -> new ArrayList<>()).add(edge);
        }
        for (Endpoint endpoint : endpoints) {
            Source source = endpoint.source();
            String unit = endpoint.unitId();
            if (source == null || unit == null || counts.get(unit) != 1
                    || !owners.containsKey(unit) || ambiguous.contains(unit)) continue;
            String screenId = owners.get(unit).getId();
            List<SchemaEdge> attached = attachedByUnit.getOrDefault(unit, List.of()).stream()
                    .filter(e -> screenEndpoint(nodes, e.getFromNodeId(), e.getFromCabinetInstanceId(), screenId, unit)
                            || screenEndpoint(nodes, e.getToNodeId(), e.getToCabinetInstanceId(), screenId, unit)).toList();
            // Multiple edges at one inlet are not an individually addressed path. Do not select
            // one by matching the controller/converter port number, wire count or drawing style.
            if (attached.size() != 1) continue;
            SchemaEdge edge = attached.get(0);
            boolean fromScreen = screenEndpoint(nodes, edge.getFromNodeId(), edge.getFromCabinetInstanceId(),
                    screenId, endpoint.unitId());
            String screenPort = fromScreen ? edge.getFromPortId() : edge.getToPortId();
            String peerCabinet = fromScreen ? edge.getToCabinetInstanceId() : edge.getFromCabinetInstanceId();
            SchemaNode peer = uniqueNode(nodes, fromScreen ? edge.getToNodeId() : edge.getFromNodeId());
            String group = fromScreen ? edge.getToPortId() : edge.getFromPortId();
            if (screenPort != null || peerCabinet != null || peer == null || peer.getMode() != SchemaMode.SIGNAL
                    || !validSocket(peer, group, false)
                    || (edge.getWireCount() != null && edge.getWireCount() <= 0)) continue;
            if (peer.getType() == SchemaNodeType.CONTROLLER
                    && source.controllerId().equals(peer.getControllerInstanceRefId())) {
                // Mirrored controller groups have fresh IDs. The chain inlet identifies the
                // source; never equate a node group/index with a frozen controller group/index.
                result.computeIfAbsent(source, k -> new ArrayList<>()).add(new Downstream(peer.getId(), group, true));
            } else if (peer.getType() == SchemaNodeType.CONVERTER) {
                result.computeIfAbsent(source, k -> new ArrayList<>()).add(new Downstream(peer.getId(), group, false));
            }
        }
        return result;
    }

    private static boolean screenEndpoint(List<SchemaNode> nodes, String nodeId, String cabinetId,
                                          String screenId, String unitId) {
        SchemaNode node = uniqueNode(nodes, nodeId);
        return node != null && node.getMode() == SchemaMode.SIGNAL && node.getType() == SchemaNodeType.SCREEN
                && screenId.equals(node.getScreenRefId()) && unitId.equals(cabinetId);
    }

    private static SchemaNode uniqueNode(List<SchemaNode> nodes, String id) {
        List<SchemaNode> found = nodes.stream().filter(n -> Objects.equals(n.getId(), id)).toList();
        return found.size() == 1 ? found.get(0) : null;
    }
    private static long countGroup(SchemaNode node, String id) {
        return node.getCards().stream().flatMap(c -> c.getPorts().stream()).filter(p -> Objects.equals(id, p.getId())).count();
    }
    private static String socketLabel(SchemaNode node, String id) {
        if (id == null) return UiText.get("portLegend", "wholeNode");
        var outputs = new ControllerInstance();
        outputs.setCards(node.getCards());
        for (int pool = 0; pool < outputs.ethernetPoolCount(); pool++) {
            var card = outputs.sendingCardAt(pool);
            if (card == null) continue;
            List<CardPort> ports = card.getPorts();
            for (int p = 0; p < ports.size(); p++) if (id.equals(ports.get(p).getId()))
                return UiText.get("portLegend", "group", pool + 1, p + 1, ports.get(p).getConnectorType());
        }
        // A separate input module has no output card number.
        var port = OpticalRouting.group(node.getCards(), id);
        if (port != null) return port.getConnectorType();
        return UiText.get("portLegend", "unavailable");
    }
    private static boolean validSocket(SchemaNode node, String id, boolean input) {
        if (id == null) return true;
        if (countGroup(node, id) != 1) return false;
        CardPort port = node.getCards().stream().flatMap(c -> c.getPorts().stream())
                .filter(p -> id.equals(p.getId())).findFirst().orElseThrow();
        return port.getCount() > 0 && (input ? port.getDirection() != PortDirection.OUT : port.getDirection() != PortDirection.IN);
    }

    public static boolean valid(AppModel model, Scene scene, String sheetId, SignalPortMapping mapping,
                                List<SignalPortMapping> mappings) {
        return valid(new Routes(model, scene, sheetId), mapping, mappings);
    }

    static boolean valid(Routes index, SignalPortMapping mapping, List<SignalPortMapping> mappings) {
        return validatedOutput(index, mapping, mappings) != null;
    }

    private static Output validatedOutput(Routes index, SignalPortMapping mapping, List<SignalPortMapping> mappings) {
        if (mapping == null || mapping.controllerId() == null) return null;
        Scene scene = index.scene;
        for (SignalChain c : scene.getSignalChains()) {
            for (var port : new OpticalRoute.Port[]{c.getRoutedPort(), c.getBackupRoutedPort()}) {
                if (port != null && Objects.equals(port.converterNodeId(), mapping.converterNodeId())
                        && Objects.equals(port.groupId(), mapping.converterPortGroupId()) && port.port() == mapping.converterPort()) return null;
            }
        }
        Source source = source(mapping);
        long sources = mappings.stream().filter(Objects::nonNull).filter(m -> source(m).equals(source)).count();
        long destinations = mappings.stream().filter(Objects::nonNull).filter(m ->
                Objects.equals(m.converterNodeId(), mapping.converterNodeId())
                && Objects.equals(m.converterPortGroupId(), mapping.converterPortGroupId())
                && m.converterPort() == mapping.converterPort()).count();
        if (sources != 1 || destinations != 1) return null;
        ControllerInstance ci = scene.getScreens().stream().flatMap(s -> s.getControllers().stream())
                .filter(c -> Objects.equals(c.getId(), mapping.controllerId())).findFirst().orElse(null);
        if (ci == null || index.addressesOf(ci).stream().filter(a -> Objects.equals(a.groupId(), source.groupId())
                && a.port() == source.port()).count() != 1) return null;
        Output found = null;
        for (Output o : index.choices(source)) {
            if (!o.mapping(source).equals(mapping)) continue;
            if (found != null) return null;
            found = o;
        }
        return found;
    }

    /** Evaluate an entire draft together. The table renderer should only read these strings. */
    public static Map<Source, String> draftLabels(AppModel model, Scene scene, String sheetId,
                                                  List<SignalPortMapping> draft) {
        Routes index = new Routes(model, scene, sheetId);
        Map<Source, String> labels = new HashMap<>();
        for (SignalPortMapping mapping : draft) {
            if (mapping == null) continue;
            Source src = source(mapping);
            Output output = validatedOutput(index, mapping, draft);
            labels.put(src, output == null ? UiText.get("portLegend", "unavailable") : output.label());
        }
        return Map.copyOf(labels);
    }

    /** null: direct/controller. Invalid declarations are visibly marked, not silently trusted. */
    public static String mappedPrefix(AppModel model, Scene scene, SchemaSheet sheet, Source source) {
        return mappedPrefix(new Routes(model, scene, sheet == null ? null : sheet.getId()), sheet, source);
    }

    static String mappedPrefix(Routes index, SchemaSheet sheet, Source source) {
        if (source == null || sheet == null || !sheet.isConverterPortLegend()) return null;
        CardPlan plan = index.resolve(sheet);
        if (plan.unavailable().contains(source)) return "";
        List<SignalPortMapping> matches = plan.effective().stream().filter(Objects::nonNull)
                .filter(m -> source(m).equals(source)).toList();
        if (matches.isEmpty()) return null;
        SignalPortMapping mapping = matches.get(0);
        if (!valid(index, mapping, plan.effective())) return "";
        SchemaNode converter = uniqueNode(index.model.schemaNodesOfSheet(index.scene, sheet.getId()), mapping.converterNodeId());
        ControllerInstance ports = new ControllerInstance(); ports.setCards(converter.getCards());
        List<Address> addresses = addresses(ports);
        Address output = addresses.stream().filter(a -> Objects.equals(a.groupId(), mapping.converterPortGroupId())
                && a.port() == mapping.converterPort()).findFirst().orElseThrow();
        boolean multipleGroups = addresses.stream().map(Address::groupId).distinct().count() > 1;
        // Group-local numbering is always used. A single group can use the compact CVT4K 1 P1-4 form.
        return converter.getLabel() + (multipleGroups ? " / " + output.groupLabel() : "");
    }
}
