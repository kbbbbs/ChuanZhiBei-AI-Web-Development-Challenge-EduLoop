package com.cupk.aiacademy.agent.definition.controller;

import com.cupk.aiacademy.agent.action.AgentActionCatalog;
import com.cupk.aiacademy.agent.action.AgentActionSpec;
import com.cupk.aiacademy.agent.core.config.AgentConfigurationParser;
import com.cupk.aiacademy.agent.core.service.AgentChatService;
import com.cupk.aiacademy.agent.definition.service.AgentDefinitionService;
import com.cupk.aiacademy.agent.planner.AgentReadToolCatalog;
import com.cupk.aiacademy.common.Result;
import com.cupk.aiacademy.common.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Projects the same catalogs used for planning. No tool execution or model request. */
@RestController
public class AgentToolSummaryController {
    private final AgentDefinitionService definitions;
    private final AgentReadToolCatalog reads;
    private final AgentActionCatalog plans;
    private final ObjectMapper mapper;

    public AgentToolSummaryController(AgentDefinitionService definitions, AgentReadToolCatalog reads,
                                      AgentActionCatalog plans, ObjectMapper mapper) {
        this.definitions = definitions;
        this.reads = reads;
        this.plans = plans;
        this.mapper = mapper;
    }

    public record Summary(int definitionId, boolean enabled, int declaredCount, long unregisteredCount,
                          List<String> reads, List<String> plans) {}

    @GetMapping("/api/agent/definitions/{agentId}/tool-summary")
    public Result summary(@PathVariable Integer agentId) {
        if (!"admin".equals(UserContext.getCurrentRoleCode())) {
            return Result.error("403", "只有管理员可以核对助手工具");
        }
        var agent = definitions.getDefinition(agentId);
        var parser = new AgentConfigurationParser(mapper);
        var configured = parser.parseEnabledTools(agent.getEnabledTools());
        boolean enabled = Integer.valueOf(1).equals(agent.getStatus());
        var effective = enabled
                ? parser.parseEnabledTools(AgentChatService.resolveEnabledTools(agent, "admin", mapper))
                : List.<String>of();
        long unregistered = configured.stream().distinct().filter(name ->
                reads.enabledSpecs(List.of(name)).isEmpty() && plans.findByToolName(name).isEmpty()).count();
        return Result.success(new Summary(agentId, enabled, configured.size(), unregistered,
                reads.enabledSpecs(effective).stream().map(spec -> spec.getToolName()).toList(),
                plans.enabledSpecs(effective).stream().map(AgentActionSpec::actionName).toList()));
    }
}
