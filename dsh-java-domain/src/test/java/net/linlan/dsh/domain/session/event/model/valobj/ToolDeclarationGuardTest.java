package net.linlan.dsh.domain.session.event.model.valobj;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.linlan.dsh.domain.model.entity.ToolEnvironmentSupport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ToolDeclarationGuardTest {

    @Test
    void requestHeaderPayloadSkipsPrototypeDeclarations() {
        Map<String, Object> safe = Map.of("name", "fs_read");
        Map<String, Object> unsafe = Map.of("name", "evil", "__proto__", Map.of("polluted", true));

        var payload = new RequestHeaderPayload(Map.of(), Map.of(), null, List.of(safe, unsafe));

        assertEquals(1, payload.tools().size());
        assertEquals("fs_read", payload.tools().get(0).get("name"));
    }

    @Test
    void skipsConstructorAndPrototypeKeys() {
        var payload = new RequestHeaderPayload(Map.of(), Map.of(), null, List.of(
                Map.of("name", "a", "constructor", "x"),
                Map.of("name", "b", "prototype", "y"),
                Map.of("name", "c")));

        assertEquals(List.of("c"), payload.tools().stream().map(t -> t.get("name")).toList());
    }

    @Test
    void sanitizeNamesSkipsPrototypeToolNames() {
        assertEquals(List.of("fs_read", "shell"),
                ToolDeclarationGuard.sanitizeNames(List.of("fs_read", "__proto__", "shell", "constructor", "prototype")));
        assertNull(ToolDeclarationGuard.sanitize(null));
        assertNull(ToolDeclarationGuard.sanitizeNames(null));
    }

    @Test
    void environmentModeEnumSerializesToName() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        for (ToolEnvironmentSupport mode : ToolEnvironmentSupport.values()) {
            assertEquals("\"" + mode.name() + "\"", mapper.writeValueAsString(mode));
            assertEquals(mode, mapper.readValue("\"" + mode.name() + "\"", ToolEnvironmentSupport.class));
        }
    }
}
