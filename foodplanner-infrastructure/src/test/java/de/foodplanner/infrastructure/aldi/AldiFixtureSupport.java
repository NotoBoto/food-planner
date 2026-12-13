package de.foodplanner.infrastructure.aldi;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

final class AldiFixtureSupport {

    private static final String DIR = "/fixtures/aldi/";
    private static final Set<String> WRAPPERS =
            Set.of("Reactive", "Ref", "ShallowReactive", "EmptyRef", "skipHydrate", "Set", "NuxtError");
    private static final Pattern NUXT_SCRIPT =
            Pattern.compile("(?is)(<script\\b[^>]*\\bid=[\"']__NUXT_DATA__[\"'][^>]*>)(.*?)(</script\\s*>)");

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private AldiFixtureSupport() {
    }

    static String load(Class<?> source, String file) throws IOException {
        try (InputStream in = source.getResourceAsStream(DIR + file)) {
            if (in == null) {
                throw new IOException("Fixture fehlt: " + file);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static String mutateNuxt(String html, Consumer<NuxtGraph> mutation) throws IOException {
        Matcher matcher = NUXT_SCRIPT.matcher(html);
        if (!matcher.find()) {
            throw new IOException("Fixture hat kein __NUXT_DATA__-Skript");
        }
        JsonNode node = MAPPER.readTree(matcher.group(2));
        if (!(node instanceof ArrayNode payload)) {
            throw new IOException("__NUXT_DATA__ ist kein Array");
        }
        NuxtGraph graph = new NuxtGraph(payload);
        mutation.accept(graph);
        String updated = matcher.group(1) + MAPPER.writeValueAsString(payload) + matcher.group(3);
        return matcher.replaceFirst(Matcher.quoteReplacement(updated));
    }

    static JsonNode product(String html) throws IOException {
        Element script = Jsoup.parse(html).selectFirst("script#__NUXT_DATA__");
        if (script == null) {
            throw new IOException("Fixture hat kein __NUXT_DATA__-Skript");
        }
        JsonNode payload = MAPPER.readTree(script.data());
        return new NuxtPayloadResolver(payload).resolveProduct().orElseThrow().node();
    }

    static final class NuxtGraph {

        private final ArrayNode payload;
        private final int productIndex;

        private NuxtGraph(ArrayNode payload) {
            this.payload = payload;
            this.productIndex = findProductIndex(payload);
        }

        void setValue(ObjectNode parent, String field, JsonNode value) {
            int index = payload.size();
            payload.add(value);
            parent.put(field, index);
        }

        void setInteger(ObjectNode parent, String field, int value) {
            setValue(parent, field, MAPPER.getNodeFactory().numberNode(value));
        }

        void setText(ObjectNode parent, String field, String value) {
            setValue(parent, field, MAPPER.getNodeFactory().textNode(value));
        }

        void setNull(ObjectNode parent, String field) {
            parent.set(field, NullNode.getInstance());
        }

        void setSellingSize(String sellingSize) {
            setValue(product(), "sellingSize", MAPPER.getNodeFactory().textNode(sellingSize));
        }

        void addPortionBasisBeforeExisting() {
            ArrayNode informations = array(product(), "multiInformations");
            int basisIndex = payload.size();
            payload.add(MAPPER.getNodeFactory().textNode("pro Portion"));
            int valuesIndex = payload.size();
            payload.add(MAPPER.createArrayNode());
            ObjectNode information = MAPPER.createObjectNode();
            information.put("nutritionalValueBasisDisplay", basisIndex);
            information.put("nutritionalValues", valuesIndex);
            int informationIndex = payload.size();
            payload.add(information);
            informations.insert(0, informationIndex);
        }

        void swapNutrientRows(String firstName, String secondName) {
            ArrayNode informations = array(product(), "multiInformations");
            NuxtPayloadResolver resolver = new NuxtPayloadResolver(payload);
            for (JsonNode informationRef : informations) {
                int informationIndex = index(informationRef);
                JsonNode information = resolver.resolve(informationIndex);
                String basis = information.path("nutritionalValueBasisDisplay").asText("");
                if (!basis.equalsIgnoreCase("pro 100 g") && !basis.equalsIgnoreCase("pro 100 ml")) {
                    continue;
                }

                ObjectNode rawInformation = objectAt(informationIndex);
                ArrayNode rows = array(rawInformation, "nutritionalValues");
                int firstIndex = -1;
                int secondIndex = -1;
                for (int i = 0; i < rows.size(); i++) {
                    JsonNode row = resolver.resolve(index(rows.get(i)));
                    String name = firstName(row);
                    if (firstName.equals(name)) {
                        firstIndex = i;
                    } else if (secondName.equals(name)) {
                        secondIndex = i;
                    }
                }
                if (firstIndex >= 0 && secondIndex >= 0) {
                    JsonNode first = rows.get(firstIndex);
                    rows.set(firstIndex, rows.get(secondIndex));
                    rows.set(secondIndex, first);
                    return;
                }
            }
            throw new IllegalStateException("Nährwertzeilen nicht gefunden: " + firstName + ", " + secondName);
        }

        ObjectNode price() {
            return object(product(), "price");
        }

        ObjectNode product() {
            return objectAt(productIndex);
        }

        private ObjectNode object(ObjectNode parent, String field) {
            return objectAt(index(parent.path(field)));
        }

        private ArrayNode array(ObjectNode parent, String field) {
            JsonNode value = payload.get(index(parent.path(field)));
            if (!(value instanceof ArrayNode array)) {
                throw new IllegalStateException("Nuxt-Feld ist kein Array: " + field);
            }
            return array;
        }

        private ObjectNode objectAt(int index) {
            JsonNode value = payload.get(index);
            if (!(value instanceof ObjectNode object)) {
                throw new IllegalStateException("Nuxt-Eintrag ist kein Objekt: " + index);
            }
            return object;
        }

        private int index(JsonNode reference) {
            if (!reference.isInt()) {
                throw new IllegalStateException("Nuxt-Referenz ist kein Index: " + reference);
            }
            int index = reference.asInt();
            while (index >= 0 && index < payload.size()) {
                JsonNode value = payload.get(index);
                if (!value.isArray() || value.size() < 2 || !WRAPPERS.contains(value.get(0).asText())
                        || !value.get(1).isInt()) {
                    return index;
                }
                index = value.get(1).asInt();
            }
            throw new IllegalStateException("Ungültiger Nuxt-Index: " + index);
        }

        private static int findProductIndex(ArrayNode payload) {
            for (JsonNode entry : payload) {
                if (entry.isObject()) {
                    for (var field : entry.properties()) {
                        if (field.getKey().startsWith(NuxtPayloadResolver.PRODUCT_KEY_PREFIX)
                                && field.getValue().isInt()) {
                            return field.getValue().asInt();
                        }
                    }
                }
            }
            throw new IllegalStateException("Produkt-Teilbaum fehlt im Nuxt-Payload");
        }

        private static String firstName(JsonNode node) {
            if (node.isObject() && node.has("name")) {
                return node.path("name").asText();
            }
            if (node.isArray()) {
                for (JsonNode child : node) {
                    String name = firstName(child);
                    if (name != null) {
                        return name;
                    }
                }
            }
            return null;
        }
    }
}
