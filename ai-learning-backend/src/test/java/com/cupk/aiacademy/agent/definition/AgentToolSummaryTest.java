package com.cupk.aiacademy.agent.definition;

import com.cupk.aiacademy.agent.action.AgentActionCatalog;
import com.cupk.aiacademy.agent.action.AgentActionPlanFactory;
import com.cupk.aiacademy.agent.definition.controller.AgentToolSummaryController;
import com.cupk.aiacademy.agent.definition.service.AgentDefinitionService;
import com.cupk.aiacademy.agent.planner.AgentReadToolCatalog;
import com.cupk.aiacademy.agent.tool.api.AgentTool;
import com.cupk.aiacademy.agent.tool.api.AgentToolOperationType;
import com.cupk.aiacademy.agent.tool.course.CourseCreatePlanTool;
import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.pojo.AgentDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentToolSummaryTest {
    private final AgentDefinitionService definitions = mock(AgentDefinitionService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentTool read = readTool("course_search", "courses");
    private final List<AgentTool> tools = List.of(read, readTool("learning_analysis_report"),
            new CourseCreatePlanTool(mock(AgentActionPlanFactory.class)));
    private final AgentToolSummaryController controller = new AgentToolSummaryController(definitions,
            new AgentReadToolCatalog(tools), new AgentActionCatalog(tools), mapper);

    @AfterEach void clear() { UserContext.clear(); }

    @Test void nonAdministratorsCannotEnumerateDefinitionsOrTools() {
        for (var role : List.of("student", "teacher")) {
            login(role);
            assertEquals("403", controller.summary(10).getCode());
        }
        verifyNoInteractions(definitions);
    }

    @Test void countsAliasesOnlyOnceAppliesRuntimeDefaultsAndDoesNotInvokeToolsOrEchoConfiguration() throws Exception {
        var definition = define("teacher_assistant", 1,
                "[\"courses\",\"course_search\",\"course_create_plan\",\"unpublished_value\"]");
        String original = definition.getEnabledTools();
        var result = controller.summary(10);
        var value = mapper.valueToTree(result.getData());
        assertEquals(4, value.path("declaredCount").asInt());
        assertEquals(1, value.path("unregisteredCount").asInt());
        assertEquals(2, value.path("reads").size());
        assertEquals("course_search", value.path("reads").get(0).asText());
        assertEquals("learning_analysis_report", value.path("reads").get(1).asText());
        assertEquals("创建课程", value.path("plans").get(0).asText());
        assertFalse(mapper.writeValueAsString(result).contains("unpublished_value"));
        assertEquals(original, definition.getEnabledTools());
        verify(read, never()).execute(any());
    }

    @Test void disabledAndCustomAssistantsNeverInheritTheDefaultCatalog() {
        define("admin_assistant",0,"[\"course_search\"]");
        var disabled = mapper.valueToTree(controller.summary(10).getData());
        assertEquals(1, disabled.path("declaredCount").asInt());
        assertFalse(disabled.path("enabled").asBoolean(true));
        assertTrue(disabled.path("reads").isEmpty());
        define("custom",1,"[]");
        var custom = mapper.valueToTree(controller.summary(10).getData());
        assertTrue(custom.path("reads").isEmpty());
        assertTrue(custom.path("plans").isEmpty());
    }

    private AgentDefinition define(String code, int status, String configured) {
        login("admin");
        var def = new AgentDefinition();
        def.setId(10);
        def.setCode(code);
        def.setStatus(status);
        def.setEnabledTools(configured);
        def.setSystemPrompt("unpublished_value");
        when(definitions.getDefinition(10)).thenReturn(def);
        return def;
    }

    private static AgentTool readTool(String name, String... aliases) {
        AgentTool tool = mock(AgentTool.class);
        when(tool.name()).thenReturn(name);
        when(tool.aliases()).thenReturn(Set.of(aliases));
        when(tool.declaredOperationType()).thenReturn(AgentToolOperationType.READ);
        return tool;
    }

    private void login(String role) {
        var user = new AuthUtils.LoginUser();
        user.setUserId(2);
        user.setRoleCode(role);
        UserContext.set(user);
    }
}
