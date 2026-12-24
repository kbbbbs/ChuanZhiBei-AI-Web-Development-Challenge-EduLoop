package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.GlobalExceptionHandler;
import com.cupk.aiacademy.config.AuthInterceptor;
import com.cupk.aiacademy.mapper.ClassStudentMapper;
import com.cupk.aiacademy.mapper.CourseMapper;
import com.cupk.aiacademy.mapper.TeachingClassMapper;
import com.cupk.aiacademy.mapper.UserMapper;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class R19PreviewControllerTest {
    private static final String PREVIEW = "/learning-content/r19/preview/parameter-experiment";
    private static final String SPATIAL = "/learning-content/r19/preview/spatial-interaction";
    private static final String RELATIONSHIP = "/learning-content/r19/preview/relationship-structure";
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        AuthUtils auth = spy(new AuthUtils());
        for (String role : List.of("student", "teacher", "admin")) {
            AuthUtils.LoginUser actor = new AuthUtils.LoginUser();
            actor.setUserId(1);
            actor.setRoleCode(role);
            doReturn(actor).when(auth).requireLogin("Bearer " + role);
        }
        PermissionService permissions = new PermissionService(auth, mock(UserMapper.class), mock(CourseMapper.class),
                mock(TeachingClassMapper.class), mock(ClassStudentMapper.class));
        AuthInterceptor interceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "authUtils", auth);
        mvc = MockMvcBuilders.standaloneSetup(new R19PreviewController(permissions, new R19SampleCatalog(new ObjectMapper())))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(interceptor)
                .build();
    }

    @Test
    void previewRequiresAnAuthenticatedTeacherOrAdministrator() throws Exception {
        for (String path : List.of(PREVIEW, SPATIAL, RELATIONSHIP)) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Bearer student"))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", "Bearer admin"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("200"));
        }
    }

    @Test
    void returnsTheSafeRegisteredSampleAndItsServerEvaluation() throws Exception {
        mvc.perform(get(PREVIEW).header("Authorization", "Bearer teacher"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.lesson.schemaVersion").value(2))
                .andExpect(jsonPath("$.data.lesson.lessonReleaseId").value("preview-parameter-experiment"))
                .andExpect(jsonPath("$.data.lesson.blocks.length()").value(3))
                .andExpect(jsonPath("$.data.lesson.blocks[1].componentId").value("parameter-experiment"))
                .andExpect(jsonPath("$.data.lesson.blocks[1].origins[0].type").value("teaching-example"))
                .andExpect(jsonPath("$.data.lesson.blocks[1].fallback").value("此活动暂时无法运行，请继续阅读本课时。"))
                .andExpect(jsonPath("$.data.lesson.blocks[1].config.grading").doesNotExist())
                .andExpect(jsonPath("$.data.limits.runtime.interactionTimeoutMs").value(1000))
                .andExpect(jsonPath("$.data.initialOutputs[0].view").value("series"))
                .andExpect(jsonPath("$.data.initialOutputs[0].values", contains(-4.0, 2.0, -1.0)))
                .andExpect(jsonPath("$.data.initialOutputs[1].values", contains(16.0, 4.0, 1.0)))
                .andExpect(jsonPath("$.data.initialOutputs[2].values", contains(1.0)));
    }

    @Test
    void returnsTheFixedSpatialSampleWithItsOriginalConfig() throws Exception {
        assertVisualProjection(SPATIAL, "spatial-interaction", "examples/spatial-interaction.json");
    }

    @Test
    void returnsTheFixedRelationshipSampleWithItsOriginalConfig() throws Exception {
        assertVisualProjection(RELATIONSHIP, "relationship-structure", "examples/relationship-structure.json");
    }

    @Test
    void previewDoesNotOfferAnArbitraryResourceOrComponentRoute() throws Exception {
        for (String path : List.of("prediction-feedback", "step-sequence", "catalog.json")) {
            mvc.perform(get("/learning-content/r19/preview/" + path).header("Authorization", "Bearer teacher"))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get(PREVIEW).param("example", "examples/prediction-feedback.json")
                        .header("Authorization", "Bearer teacher"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lesson.blocks[1].componentId").value("parameter-experiment"));
    }

    private void assertVisualProjection(String path, String component, String resource) throws Exception {
        var response = mvc.perform(get(path).header("Authorization", "Bearer teacher"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.lesson.schemaVersion").value(2))
                .andExpect(jsonPath("$.data.lesson.lessonReleaseId").value("preview-" + component))
                .andExpect(jsonPath("$.data.lesson.blocks[1].componentId").value(component))
                .andExpect(jsonPath("$.data.lesson.blocks[1].origins[0].type").value("teaching-example"))
                .andExpect(jsonPath("$.data.lesson.blocks[1].fallback").value("此活动暂时无法运行，请继续阅读本课时。"))
                .andExpect(jsonPath("$.data.initialOutputs.length()").value(0))
                .andReturn().getResponse();
        ObjectMapper mapper = new ObjectMapper();
        try (var content = getClass().getClassLoader().getResourceAsStream("learning-content/r19/" + resource)) {
            var expected = mapper.readTree(content).at("/blocks/1/config");
            var projected = mapper.readTree(response.getContentAsByteArray()).at("/data/lesson/blocks/1/config");
            assertEquals(expected, projected);
        }
    }
}
