package net.linlan.dsh.infrastructure.gateway;

import net.linlan.dsh.infrastructure.gateway.dto.ToolCatalogRequestDTO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ToolCatalogGatewayServiceTest {

    @Test
    void resolveSkipsPrototypeNamesAndDeduplicates() {
        var service = new ToolCatalogGatewayService();

        var result = service.resolve(new ToolCatalogRequestDTO(
                List.of("fs_read", "__proto__", "fs_read", "constructor", "prototype")));

        assertEquals(List.of("fs_read"), result.enabledTools());
    }
}
