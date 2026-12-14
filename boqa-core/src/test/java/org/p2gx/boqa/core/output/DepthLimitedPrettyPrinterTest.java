package org.p2gx.boqa.core.output;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DepthLimitedPrettyPrinterTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private static final String NESTED_JSON =
            "{\"name\":\"a\",\"items\":[{\"id\":1,\"tags\":[\"x\",\"y\"]},{\"id\":2,\"tags\":[]}]}";

    @Test
    void testIndentsDownToMaxDepthOnly() throws IOException {
        JsonNode tree = mapper.readTree(NESTED_JSON);
        String json = mapper.writer(new DepthLimitedPrettyPrinter(2)).writeValueAsString(tree);

        // Depth 1 (the object) and 2 (the items list) are indented; each item stays on one line
        assertEquals(List.of(
                "{",
                "  \"name\" : \"a\",",
                "  \"items\" : [",
                "    {\"id\" : 1,\"tags\" : [\"x\",\"y\"]},",
                "    {\"id\" : 2,\"tags\" : []}",
                "  ]",
                "}"), json.lines().toList());
    }

    @Test
    void testKeepsContent() throws IOException {
        JsonNode tree = mapper.readTree(NESTED_JSON);
        for (int maxDepth = 0; maxDepth <= 4; maxDepth++) {
            String json = mapper.writer(new DepthLimitedPrettyPrinter(maxDepth)).writeValueAsString(tree);
            assertEquals(tree, mapper.readTree(json), "maxDepth " + maxDepth);
        }
    }
}
