package com.niranjankagri.testingagent.tools;

import java.util.List;
import java.util.Map;

/** The gateway in the same process: no MCP, same checks. Used by tests that need many fast runs. */
public final class LocalToolChannel implements ToolChannel {

    private final ToolGateway gateway;

    public LocalToolChannel(ToolGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public List<ToolSpec> tools() {
        return gateway.visibleTools();
    }

    @Override
    public ToolResult call(String tool, Map<String, Object> arguments) {
        return gateway.call(tool, arguments);
    }
}
