package com.cupk.aiacademy.agent.core.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cupk.aiacademy.agent.core.config.AgentChatProperties;
import com.cupk.aiacademy.agent.core.config.AgentConfigurationParser;
import com.cupk.aiacademy.agent.core.exception.AgentModelCallException;
import com.cupk.aiacademy.agent.core.llm.AgentModelDiagnostics;
import com.cupk.aiacademy.agent.core.llm.ChatModelClient;
import com.cupk.aiacademy.agent.core.llm.ChatModelTimeoutException;
import com.cupk.aiacademy.agent.core.prompt.AgentPromptAssembler;
import com.cupk.aiacademy.agent.knowledge.KnowledgeContextProvider;
import com.cupk.aiacademy.rag.chat.GroundedAnswer;
import com.cupk.aiacademy.agent.action.AgentActionClarificationDraft;
import com.cupk.aiacademy.agent.action.AgentPendingAction;
import com.cupk.aiacademy.agent.action.AgentPendingActionResponse;
import com.cupk.aiacademy.agent.action.AgentPendingActionStore;
import com.cupk.aiacademy.agent.orchestrator.AgentDirectActionReply;
import com.cupk.aiacademy.agent.planner.SchemaDrivenReadToolPlanner;
import com.cupk.aiacademy.agent.planner.SchemaDrivenAgentPlanner;
import com.cupk.aiacademy.agent.planner.AgentPlanningException;
import com.cupk.aiacademy.agent.planner.AgentPlanningOutcome;
import com.cupk.aiacademy.agent.planner.UnifiedAgentPlanner;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.dto.AgentChatRequest;
import com.cupk.aiacademy.dto.AgentChatResponse;
import com.cupk.aiacademy.dto.AgentMessageResponse;
import com.cupk.aiacademy.dto.AgentSessionCreateRequest;
import com.cupk.aiacademy.dto.AgentSessionUpdateRequest;
import com.cupk.aiacademy.mapper.AgentDefinitionMapper;
import com.cupk.aiacademy.mapper.AgentMessageMapper;
import com.cupk.aiacademy.mapper.AgentSessionMapper;
import com.cupk.aiacademy.pojo.AgentDefinition;
import com.cupk.aiacademy.pojo.AgentMessage;
import com.cupk.aiacademy.pojo.AgentSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;


@Service
public class AgentChatService {
    /**
     * Agent 聊天服务的基础配置常量：包含默认提示词、默认 Agent、状态值和失败兜底文案。
     */
    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);
    private static final int DEFAULT_AGENT_ID = 1;
    private static final String DEFAULT_AGENT_CODE = "learning_assistant";
    private static final String NO_AGENT_TOOLS = "[]";
    private static final String DEFAULT_AGENT_ENABLED_TOOLS = "["
            + "\"course_search\","
            + "\"course_category_search\","
            + "\"course_by_category_search\","
            + "\"chapter_search\","
            + "\"lesson_search\","
            + "\"course_structure_search\","
            + "\"course_resource_search\","
            + "\"teaching_class_search\","
            + "\"homework_search\","
            + "\"homework_submission_stats\","
            + "\"exam_session_search\","
            + "\"exam_record_search\","
            + "\"exam_stats\","
            + "\"exam_paper_search\","
            + "\"question_search\","
            + "\"notice_search\","
            + "\"grade_record_search\","
            + "\"learning_progress\","
            + "\"learning_plan\","
            + "\"learning_analysis_report\","
            + "\"paper_local_search\","
            + "\"teacher_application_search\","
            + "\"import_log_search\","
            + "\"course_stats\","
            + "\"course_create_plan\","
            + "\"course_update_plan\","
            + "\"course_status_plan\","
            + "\"course_delete_plan\","
            + "\"course_category_create_plan\","
            + "\"course_category_update_plan\","
            + "\"course_category_delete_plan\","
            + "\"chapter_create_plan\","
            + "\"chapter_update_plan\","
            + "\"chapter_sort_plan\","
            + "\"chapter_delete_plan\","
            + "\"lesson_create_plan\","
            + "\"lesson_update_plan\","
            + "\"lesson_sort_plan\","
            + "\"lesson_status_plan\","
            + "\"course_resource_attach_plan\","
            + "\"course_resource_remove_plan\","
            + "\"teaching_class_create_plan\","
            + "\"teaching_class_update_plan\","
            + "\"teaching_class_status_plan\","
            + "\"class_student_add_plan\","
            + "\"class_student_remove_plan\","
            + "\"class_student_status_plan\","
            + "\"notice_create_plan\","
            + "\"notice_update_plan\","
            + "\"notice_status_plan\","
            + "\"homework_create_plan\","
            + "\"homework_update_plan\","
            + "\"homework_delete_plan\","
            + "\"homework_submission_grade_plan\","
            + "\"exam_session_create_plan\","
            + "\"exam_session_close_plan\","
            + "\"exam_answer_grade_plan\","
            + "\"exam_paper_create_plan\","
            + "\"exam_paper_update_plan\","
            + "\"exam_paper_delete_plan\","
            + "\"exam_paper_question_add_plan\","
            + "\"exam_paper_question_remove_plan\","
            + "\"exam_paper_question_update_plan\","
            + "\"question_create_plan\","
            + "\"question_update_plan\","
            + "\"question_delete_plan\","
            + "\"grade_record_create_plan\","
            + "\"grade_record_update_plan\","
            + "\"grade_record_delete_plan\","
            + "\"teacher_application_review_plan\""
            + "]";
    private static final int ACTIVE_STATUS = 1;
    private static final int DELETED_STATUS = 0;
    private static final String ACTION_CLARIFICATION_TOOL_NAME = "action_clarification";
    private static final String MODEL_FAILURE_CONTENT = "Agent 处理失败，请稍后重试。";
    /**
     * 外部依赖：模型调用、配置、数据库 Mapper、JSON 处理、知识库检索和工具调用。
     */
    @Autowired(required = false)
    private com.cupk.aiacademy.analysis.LearningAnalysisReportService learningReports;

    private final ChatModelClient chatModelClient;
    private final AgentChatProperties chatProperties;
    private final AgentDefinitionMapper agentDefinitionMapper;
    private final AgentSessionMapper sessionMapper;
    private final AgentMessageMapper messageMapper;
    private final ObjectMapper objectMapper;
    private final KnowledgeContextProvider knowledgeContextProvider;
    private final AgentPromptAssembler promptAssembler;
    private final SchemaDrivenAgentPlanner schemaDrivenAgentPlanner;
    private final SchemaDrivenReadToolPlanner schemaDrivenReadToolPlanner;
    private final UnifiedAgentPlanner unifiedAgentPlanner;
    private final AgentPendingActionStore pendingActionStore;

    /**
     * Spring 注入使用的构造方法。
     */
    @Autowired
    public AgentChatService(ChatModelClient chatModelClient,
                            AgentChatProperties chatProperties,
                            AgentDefinitionMapper agentDefinitionMapper,
                            AgentSessionMapper sessionMapper,
                            AgentMessageMapper messageMapper,
                            ObjectMapper objectMapper,
                            KnowledgeContextProvider knowledgeContextProvider,
                            ObjectProvider<SchemaDrivenAgentPlanner> schemaDrivenAgentPlannerProvider,
                            ObjectProvider<SchemaDrivenReadToolPlanner> schemaDrivenReadToolPlannerProvider,
                            ObjectProvider<UnifiedAgentPlanner> unifiedAgentPlannerProvider,
                            ObjectProvider<AgentPendingActionStore> pendingActionStoreProvider
    ) {
        this(
                chatModelClient,
                chatProperties,
                agentDefinitionMapper,
                sessionMapper,
                messageMapper,
                objectMapper,
                knowledgeContextProvider,
                schemaDrivenAgentPlannerProvider == null ? null : schemaDrivenAgentPlannerProvider.getIfAvailable(),
                schemaDrivenReadToolPlannerProvider == null ? null : schemaDrivenReadToolPlannerProvider.getIfAvailable(),
                unifiedAgentPlannerProvider == null ? null : unifiedAgentPlannerProvider.getIfAvailable(),
                pendingActionStoreProvider == null ? null : pendingActionStoreProvider.getIfAvailable()
        );
    }

    /**
     * 测试或内部构造使用的简化构造方法，允许调用方注入自定义执行器并跳过知识库、工具服务依赖。
     */
    AgentChatService(ChatModelClient chatModelClient,
                     AgentChatProperties chatProperties,
                     AgentDefinitionMapper agentDefinitionMapper,
                     AgentSessionMapper sessionMapper,
                     AgentMessageMapper messageMapper
    ) {
        this(
                chatModelClient,
                chatProperties,
                agentDefinitionMapper,
                sessionMapper,
                messageMapper,
                new ObjectMapper(),
                null,
                (SchemaDrivenAgentPlanner) null,
                (SchemaDrivenReadToolPlanner) null,
                (UnifiedAgentPlanner) null
        );
    }

    /**
     * 统一初始化入口，负责设置默认配置和默认 ObjectMapper。
     */
    AgentChatService(ChatModelClient chatModelClient,
                     AgentChatProperties chatProperties,
                     AgentDefinitionMapper agentDefinitionMapper,
                     AgentSessionMapper sessionMapper,
                     AgentMessageMapper messageMapper,
                     ObjectMapper objectMapper,
                     KnowledgeContextProvider knowledgeContextProvider,
                     SchemaDrivenAgentPlanner schemaDrivenAgentPlanner,
                     SchemaDrivenReadToolPlanner schemaDrivenReadToolPlanner
    ) {
        this(chatModelClient, chatProperties, agentDefinitionMapper, sessionMapper, messageMapper,
                objectMapper, knowledgeContextProvider, schemaDrivenAgentPlanner,
                schemaDrivenReadToolPlanner, null);
    }

    AgentChatService(ChatModelClient chatModelClient,
                     AgentChatProperties chatProperties,
                     AgentDefinitionMapper agentDefinitionMapper,
                     AgentSessionMapper sessionMapper,
                     AgentMessageMapper messageMapper,
                     ObjectMapper objectMapper,
                     KnowledgeContextProvider knowledgeContextProvider,
                     SchemaDrivenAgentPlanner schemaDrivenAgentPlanner,
                     SchemaDrivenReadToolPlanner schemaDrivenReadToolPlanner,
                     UnifiedAgentPlanner unifiedAgentPlanner
    ) {
        this(chatModelClient, chatProperties, agentDefinitionMapper, sessionMapper, messageMapper,
                objectMapper, knowledgeContextProvider, schemaDrivenAgentPlanner,
                schemaDrivenReadToolPlanner, unifiedAgentPlanner, null);
    }

    AgentChatService(ChatModelClient chatModelClient,
                     AgentChatProperties chatProperties,
                     AgentDefinitionMapper agentDefinitionMapper,
                     AgentSessionMapper sessionMapper,
                     AgentMessageMapper messageMapper,
                     ObjectMapper objectMapper,
                     KnowledgeContextProvider knowledgeContextProvider,
                     SchemaDrivenAgentPlanner schemaDrivenAgentPlanner,
                     SchemaDrivenReadToolPlanner schemaDrivenReadToolPlanner,
                     UnifiedAgentPlanner unifiedAgentPlanner,
                     AgentPendingActionStore pendingActionStore
    ) {
        this.chatModelClient = chatModelClient;
        this.chatProperties = chatProperties == null ? new AgentChatProperties() : chatProperties;
        this.agentDefinitionMapper = agentDefinitionMapper;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
        this.knowledgeContextProvider = knowledgeContextProvider;
        AgentConfigurationParser configurationParser = new AgentConfigurationParser(this.objectMapper);
        this.promptAssembler = new AgentPromptAssembler(this.chatProperties,
                configurationParser,
                this.knowledgeContextProvider);
        this.schemaDrivenAgentPlanner = schemaDrivenAgentPlanner;
        this.schemaDrivenReadToolPlanner = schemaDrivenReadToolPlanner;
        this.unifiedAgentPlanner = unifiedAgentPlanner;
        this.pendingActionStore = pendingActionStore;
    }

    /**
     * 创建 Agent 会话：确定 Agent、绑定当前用户、初始化标题和状态，并写入数据库。
     */
    @Transactional
    public AgentSession createSession(AgentSessionCreateRequest request) {
        Integer agentId = request != null && request.getAgentId() != null ? request.getAgentId() : DEFAULT_AGENT_ID;
        AgentDefinition agent = ensureAgentDefinition(agentId);

        // 组装新会话的持久化字段，标题为空时使用“新会话”作为默认标题。
        AgentSession session = new AgentSession();
        session.setAgentId(agent.getId());
        session.setUserId(currentUserId(request));
        session.setTitle(firstNotBlank(request == null ? null : request.getTitle(), "新会话"));
        session.setStatus(ACTIVE_STATUS);
        session.setCreateTime(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());
        sessionMapper.insert(session);
        return session;
    }

    /**
     * 查询当前用户的有效会话列表；存在登录上下文时优先使用当前登录用户，避免越权传入 userId。
     */
    @Transactional(readOnly = true)
    public List<AgentSession> listSessions(Integer userId) {
        QueryWrapper<AgentSession> query = new QueryWrapper<>();
        query.eq("status", ACTIVE_STATUS);

        // HTTP 请求中以 UserContext 为准；没有登录上下文时兼容内部调用传入的 userId。
        Integer currentUserId = UserContext.getCurrentUserId();
        Integer targetUserId = currentUserId == null ? userId : currentUserId;
        if (targetUserId != null) {
            query.eq("user_id", targetUserId);
        }

        query.orderByDesc("update_time").orderByDesc("id");
        return sessionMapper.selectList(query);
    }

    /**
     * 修改当前用户自己的 Agent 会话标题：先校验标题，再通过 ensureSession 完成存在性和归属校验。
     */
    @Transactional
    public AgentSession updateSession(Integer sessionId, AgentSessionUpdateRequest request) {
        if (request == null || isBlank(request.getTitle())) {
            throw new BusinessException("会话标题不能为空");
        }
        AgentSession session = ensureSession(sessionId);
        session.setTitle(request.getTitle().trim());
        session.setUpdateTime(LocalDateTime.now());
        sessionMapper.updateById(session);
        return session;
    }

    /**
     * 软删除 Agent 会话：不物理删除数据，只把状态改为已删除并刷新更新时间。
     */
    @Transactional
    public void deleteSession(Integer sessionId) {
        AgentSession session = ensureSession(sessionId);
        session.setStatus(DELETED_STATUS);
        session.setUpdateTime(LocalDateTime.now());
        sessionMapper.updateById(session);
    }

    /**
     * 查询指定会话的历史消息，并转换为接口响应对象。
     */
    @Transactional(readOnly = true)
    public List<AgentMessageResponse> listMessages(Integer sessionId) {
        ensureSession(sessionId);
        return loadMessages(sessionId).stream()
                .map(this::toMessageResponse)
                .toList();
    }

    /**
     * 普通非流式聊天入口：保存用户消息、调用模型、保存助手回复，并返回当前问答的消息 ID 和内容。
     */
    @Transactional(noRollbackFor = AgentModelCallException.class)
    public AgentChatResponse chat(Integer sessionId, AgentChatRequest request) {
        if (request == null || isBlank(request.getContent())) {
            throw new BusinessException("消息内容不能为空");
        }
        // 会话和 Agent 定义校验，确保请求只能进入有效且有权限访问的会话。
        AgentSession session = ensureSession(sessionId);
        AgentDefinition agent = ensureAgentDefinition(session.getAgentId());
        String content = request.getContent().trim();
        List<AgentMessage> historyMessages = loadMessages(sessionId);
        // Old grounded replies remain protected even when an Agent has since changed its bindings.
        historyMessages.forEach(this::readKnowledgeEvidence);
        AgentActionClarificationDraft activeDraft = readActiveClarificationDraft(historyMessages);
        long deadlineNanos = System.nanoTime()
                + Duration.ofSeconds(chatProperties.getRequestTimeoutSeconds()).toNanos();

        Optional<AgentDirectActionReply> directReply = Optional.empty();
        String selectedToolContext = "";
        com.cupk.aiacademy.agent.tool.api.AgentToolResult reportResult = null;
        try {
            if (canUseAgentTools()) {
                if (activeDraft != null && isClarificationCancellation(content)) {
                    directReply = Optional.of(new AgentDirectActionReply("已取消本次操作。", null));
                } else if (activeDraft != null && schemaDrivenAgentPlanner != null) {
                    directReply = schemaDrivenAgentPlanner.tryContinue(agent, activeDraft, content);
                }
                if (directReply.isEmpty() && unifiedAgentPlanner != null) {
                    AgentPlanningOutcome outcome = unifiedAgentPlanner.plan(agent, content);
                    directReply = Optional.ofNullable(outcome.getDirectReply());
                    reportResult = outcome.getReadToolResult();
                    selectedToolContext = outcome.getToolContext() == null ? "" : outcome.getToolContext();
                } else if (directReply.isEmpty() && unifiedAgentPlanner == null) {
                    directReply = schemaDrivenAgentPlanner == null
                            ? Optional.empty()
                            : schemaDrivenAgentPlanner.tryPlan(agent, content);
                    if (directReply.isEmpty()) {
                        selectedToolContext = schemaDrivenReadToolPlanner == null
                                ? ""
                                : schemaDrivenReadToolPlanner.planToolContext(agent, content);
                    }
                }
            }
        } catch (AgentPlanningException e) {
            AgentMessage userMessage = setMessage(sessionId, "user", content);
            ensureSessionTitle(session, content);
            AgentMessage assistantMessage = setMessage(
                    sessionId, "assistant", e.getUserMessage(), null, activeDraft);
            touchSession(sessionId);
            log.warn("Agent planning stopped with user-facing feedback: sessionId={}, attempts={}, errors={}, message={}",
                    sessionId, e.getAttempts(), e.getValidationErrors(), e.getMessage());
            return toChatResponse(sessionId, userMessage.getId(), assistantMessage);
        } catch (Exception e) {
            AgentMessage userMessage = setMessage(sessionId, "user", content);
            ensureSessionTitle(session, content);
            throw recordModelFailure(sessionId, userMessage.getId(), e);
        }

        if (reportResult != null && "learning_analysis_report".equals(reportResult.toolName()) && learningReports != null) {
            var report = learningReports.createFromTool(reportResult, UUID.randomUUID().toString(), agent.getId());
            AgentMessage userMessage = setMessage(sessionId, "user", content);
            ensureSessionTitle(session, content);
            AgentMessage answer = setMessage(sessionId, "assistant", "学情报告任务已创建，正在生成。\n\n[查看报告](/grade-analysis?reportId=" + report.id() + ")");
            answer.setToolName("learning_analysis_report");
            answer.setToolResult(report.id());
            messageMapper.updateById(answer);
            touchSession(sessionId);
            var response = toChatResponse(sessionId, userMessage.getId(), answer);
            response.setReportId(report.id());
            response.setReportStatus(report.status());
            return response;
        }

        if (directReply.isPresent()) {
            AgentDirectActionReply reply = directReply.get();
            AgentMessage userMessage = setMessage(sessionId, "user", content);
            ensureSessionTitle(session, content);
            AgentMessage assistantMessage = setMessage(
                    sessionId,
                    "assistant",
                    reply.content(),
                    reply.pendingAction(),
                    reply.clarificationDraft()
            );
            touchSession(sessionId);
            return toChatResponse(sessionId, userMessage.getId(), assistantMessage, reply.pendingAction());
        }


        // 构造包含系统提示词、知识库/工具上下文和历史消息的模型 Prompt，并先落库用户消息。
        AgentPromptAssembler.PromptEnvelope envelope = promptAssembler.buildContextualPrompt(
                agent, historyMessages, content, selectedToolContext);
        Prompt prompt = envelope.prompt();
        AgentMessage userMessage = setMessage(sessionId, "user", content);
        ensureSessionTitle(session, content);

        // 调用模型失败时记录一条兜底助手消息，便于前端和历史记录展示失败轨迹。
        ChatResponse chatResponse;
        try {
            chatResponse = chatModelClient.call(prompt, remainingTimeout(deadlineNanos));
        } catch (Exception e) {
            throw recordModelFailure(sessionId, userMessage.getId(), e);
        }

        String assistantContent = guardUnsupportedOperationClaim(assistantContent(chatResponse));
        if (isBlank(assistantContent)) {
            throw recordModelFailure(sessionId,
                    userMessage.getId(),
                    emptyModelResponseFailure(sessionId, userMessage.getId(), null));
        }

        // 模型成功返回后保存助手消息，刷新会话排序时间并组装响应。
        var evidence = envelope.retrieval();
        promptAssembler.requireReadableEvidence(evidence);
        if ("NO_EVIDENCE".equals(evidence.status()) || "RETRIEVAL_DISABLED".equals(evidence.status()))
            assistantContent = "当前绑定资料中没有可用于回答的依据。请补充相关资料、调整问题或启用知识检索。";
        var grounded = evidence.citations().isEmpty() ? null : GroundedAnswer.validate(assistantContent, evidence.citations());
        if (grounded != null) assistantContent = grounded.answer();
        AgentMessage assistantMessage = setMessage(sessionId, "assistant", assistantContent);
        if (!"NO_KNOWLEDGE".equals(evidence.status())) {
            try {
                var recorded = new KnowledgeContextProvider.Retrieval(evidence.context(),
                        grounded == null ? List.of() : grounded.citations(), evidence.mode(),
                        grounded == null ? evidence.status() : grounded.status(), evidence.warning());
                assistantMessage.setToolName("native_rag");
                assistantMessage.setToolResult(objectMapper.writeValueAsString(recorded));
                messageMapper.updateById(assistantMessage);
            } catch (Exception error) {
                throw new BusinessException("知识库回答来源记录失败，请重试");
            }
        }
        touchSession(sessionId);

        return toChatResponse(sessionId, userMessage.getId(), assistantMessage);
    }

    /** Shared tool step used by the unified assistant without a second chat/model pipeline. */
    public record AssistantToolStep(AgentDirectActionReply reply, String context,
                                    com.cupk.aiacademy.agent.tool.api.AgentToolResult reportResult,
                                    Map<String, Object> pageAction) {
        public AssistantToolStep(AgentDirectActionReply reply, String context) { this(reply, context, null, null); }
        public AssistantToolStep(AgentDirectActionReply reply, String context,
                                 com.cupk.aiacademy.agent.tool.api.AgentToolResult reportResult) { this(reply, context, reportResult, null); }
    }

    public com.cupk.aiacademy.analysis.LearningAnalysisReportService.Report createAssistantLearningReport(
            Integer sessionId, com.cupk.aiacademy.agent.tool.api.AgentToolResult result, String requestId) {
        var session = ensureSession(sessionId);
        if (learningReports == null) throw new BusinessException("学情分析服务不可用");
        String key = "assistant-" + UUID.nameUUIDFromBytes((sessionId + ":" + requestId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return learningReports.createFromTool(result, key, session.getAgentId());
    }

    public Integer assistantAgentId() {
        String role = UserContext.getCurrentRoleCode();
        String code = "teacher".equals(role) ? "teacher_assistant" : "admin".equals(role) ? "admin_assistant" : DEFAULT_AGENT_CODE;
        var selected = agentDefinitionMapper.selectOne(new QueryWrapper<AgentDefinition>().eq("code", code).eq("status", ACTIVE_STATUS));
        return ensureAgentDefinition(selected == null ? DEFAULT_AGENT_ID : selected.getId()).getId();
    }

    public Prompt assistantPrompt(Integer sessionId, List<org.springframework.ai.chat.messages.Message> messages) {
        var session = ensureSession(sessionId);
        return promptAssembler.buildAssistantPrompt(ensureAgentDefinition(session.getAgentId()), messages);
    }

    public AssistantToolStep planAssistantTools(Integer sessionId, String content) {
        return planAssistantTools(sessionId, content, false);
    }

    public AssistantToolStep planAssistantPageTools(Integer sessionId, String content) {
        return planAssistantTools(sessionId, content, true);
    }

    private AssistantToolStep planAssistantTools(Integer sessionId, String content, boolean pageHandoff) {
        AgentSession session = ensureSession(sessionId);
        AgentDefinition agent = ensureAgentDefinition(session.getAgentId());
        // Course evidence is selected by the session scope, independently of Agent bindings.
        agent.setKnowledgeBaseIds("[]");
        var history = loadMessages(sessionId);
        if (!history.isEmpty() && "user".equals(history.getLast().getRole()))
            history = history.subList(0, history.size() - 1);
        var draft = readActiveClarificationDraft(history);
        if (pageHandoff && draft != null && "course.create".equals(draft.actionCode())) draft = null;
        if (draft != null && isClarificationCancellation(content))
            return new AssistantToolStep(new AgentDirectActionReply("已取消本次操作。", null), "");
        if (draft != null && schemaDrivenAgentPlanner != null) {
            var continuation = schemaDrivenAgentPlanner.tryContinue(agent, draft, content);
            if (continuation.isPresent()) return new AssistantToolStep(continuation.get(), "");
        }
        if (unifiedAgentPlanner == null) return new AssistantToolStep(null, "");
        var outcome = pageHandoff ? unifiedAgentPlanner.planForPage(agent, content) : unifiedAgentPlanner.plan(agent, content);
        return new AssistantToolStep(outcome.getDirectReply(), outcome.getToolContext(), outcome.getReadToolResult(), outcome.getPageAction());
    }

    private String guardUnsupportedOperationClaim(String content) {
        if (isBlank(content)) {
            return content;
        }
        List<String> unsupportedClaims = List.of(
                "系统已生成待确认操作",
                "系统已生成待确认动作",
                "已生成待确认操作",
                "已生成待确认动作",
                "待确认操作已生成",
                "待确认动作已生成",
                "请通过待确认操作入口",
                "请前往待确认操作"
        );
        if (unsupportedClaims.stream().noneMatch(content::contains)) {
            return content;
        }
        log.warn("Blocked unsupported pending-action claim from ordinary model response");
        return "本轮未生成待确认动作，请重新说明要执行的操作。";
    }

    /**
     * 兼容旧调用方，默认使用主 Agent 完成单轮问答。
     */
    public String chatOnce(String content) {
        return chatOnce(DEFAULT_AGENT_ID, content);
    }

    /**
     * 单轮无会话聊天入口：使用指定 Agent 的提示词、模型参数和 RAG 配置，但不保存历史记录。
     */
    public String chatOnce(Integer agentId, String content) {
        if (isBlank(content)) {
            throw new BusinessException("消息内容不能为空");
        }

        AgentDefinition agent = ensureAgentDefinition(agentId == null ? DEFAULT_AGENT_ID : agentId);
        var envelope = promptAssembler.buildContextualPrompt(agent, List.of(), content.trim(), "");
        Prompt prompt = envelope.prompt();
        long deadlineNanos = System.nanoTime()
                + Duration.ofSeconds(chatProperties.getRequestTimeoutSeconds()).toNanos();

        ChatResponse chatResponse;
        try {
            chatResponse = chatModelClient.call(prompt, remainingTimeout(deadlineNanos));
        } catch (Exception e) {
            throw modelFailure(null, null, null, e);
        }
        String assistantContent = guardUnsupportedOperationClaim(assistantContent(chatResponse));
        if (isBlank(assistantContent)) {
            throw emptyModelResponseFailure(null, null, null);
        }
        promptAssembler.requireReadableEvidence(envelope.retrieval());
        if ("NO_EVIDENCE".equals(envelope.retrieval().status()) || "RETRIEVAL_DISABLED".equals(envelope.retrieval().status()))
            return "当前绑定资料中没有可用于回答的依据。请补充相关资料、调整问题或启用知识检索。";
        return envelope.retrieval().citations().isEmpty() ? assistantContent
                : GroundedAnswer.validate(assistantContent, envelope.retrieval().citations()).answer();
    }

    /**
     * 记录模型调用失败的助手消息，再抛出异常，让事务保留这次失败轨迹。
     */
    private AgentModelCallException recordModelFailure(Integer sessionId, Integer userMessageId, Exception cause) {
        AgentModelDiagnostics diagnostics;
        Throwable exceptionCause = cause;
        if (cause instanceof AgentModelCallException agentException) {
            diagnostics = agentException.getDiagnostics() == null
                    ? AgentModelDiagnostics.from(chatModelClient.provider(), chatModelClient.configuredModel(), agentException)
                    : agentException.getDiagnostics();
            exceptionCause = agentException.getCause();
        } else {
            diagnostics = AgentModelDiagnostics.from(chatModelClient.provider(), chatModelClient.configuredModel(), cause);
        }
        String userMessage = modelFailureContent(diagnostics);
        AgentMessage assistantMessage = setMessage(sessionId, "assistant", userMessage);
        touchSession(sessionId);
        AgentModelCallException exception = new AgentModelCallException(
                userMessage,
                sessionId,
                userMessageId,
                assistantMessage.getId(),
                diagnostics,
                exceptionCause
        );
        log.warn("Agent model call failed: provider={}, model={}, category={}, sessionId={}, userMessageId={}, root={}",
                exception.getDiagnostics() == null ? "unknown" : exception.getDiagnostics().provider(),
                exception.getDiagnostics() == null ? "unknown" : exception.getDiagnostics().model(),
                exception.getDiagnostics() == null ? "unknown" : exception.getDiagnostics().category(),
                sessionId,
                userMessageId,
                exception.getDiagnostics() == null ? "" : exception.getDiagnostics().rootMessage(),
                cause);
        return exception;
    }

    /**
     * 把一次聊天结果转换为接口响应对象，包含会话 ID、用户消息 ID、助手消息 ID、内容和创建时间。
     */
    private AgentChatResponse toChatResponse(Integer sessionId, Integer userMessageId, AgentMessage assistantMessage) {
        return toChatResponse(sessionId, userMessageId, assistantMessage, null);
    }

    private AgentChatResponse toChatResponse(Integer sessionId,
                                             Integer userMessageId,
                                             AgentMessage assistantMessage,
                                             AgentPendingActionResponse pendingAction) {
        AgentChatResponse response = new AgentChatResponse();
        response.setSessionId(sessionId);
        response.setUserMessageId(userMessageId);
        response.setAssistantMessageId(assistantMessage.getId());
        response.setContent(assistantMessage.getContent());
        response.setPendingAction(pendingAction);
        response.setCreateTime(assistantMessage.getCreateTime());
        var evidence = readKnowledgeEvidence(assistantMessage);
        response.setCitations(evidence.citations());
        response.setRetrievalMode(evidence.mode());
        response.setKnowledgeStatus(evidence.status());
        response.setKnowledgeWarning(evidence.warning());
        return response;
    }

    private AgentModelCallException modelFailure(Integer sessionId,
                                                 Integer userMessageId,
                                                 Integer assistantMessageId,
                                                 Exception cause) {
        AgentModelDiagnostics diagnostics = AgentModelDiagnostics.from(
                chatModelClient.provider(),
                chatModelClient.configuredModel(),
                cause);
        return modelFailure(sessionId, userMessageId, assistantMessageId, diagnostics, cause);
    }

    private AgentModelCallException modelFailure(Integer sessionId,
                                                 Integer userMessageId,
                                                 Integer assistantMessageId,
                                                 AgentModelDiagnostics diagnostics,
                                                 Throwable cause) {
        return new AgentModelCallException(modelFailureContent(diagnostics),
                sessionId,
                userMessageId,
                assistantMessageId,
                diagnostics,
                cause);
    }

    private String modelFailureContent(AgentModelDiagnostics diagnostics) {
        String category = diagnostics == null ? "UNKNOWN" : diagnostics.category();
        return switch (category) {
            case "AUTHENTICATION", "PERMISSION", "INVALID_REQUEST" ->
                    "Agent 模型配置异常，请联系管理员。";
            case "RATE_LIMIT" -> "当前请求较多，请稍后再试。";
            case "TIMEOUT" -> "Agent 响应超时，请重新发送。";
            case "NETWORK" -> "暂时无法连接模型服务，请稍后再试。";
            case "PROVIDER_ERROR" -> "模型服务暂时异常，请稍后再试。";
            case AgentModelDiagnostics.EMPTY_RESPONSE -> "模型没有返回内容，请重新发送。";
            default -> MODEL_FAILURE_CONTENT;
        };
    }

    private AgentModelCallException emptyModelResponseFailure(Integer sessionId,
                                                              Integer userMessageId,
                                                              Integer assistantMessageId) {
        return modelFailure(sessionId,
                userMessageId,
                assistantMessageId,
                AgentModelDiagnostics.emptyResponse(chatModelClient.provider(), chatModelClient.configuredModel()),
                null);
    }

    /**
     * 从 Spring AI 的 ChatResponse 中安全提取助手回复正文，任意层级为空时返回空字符串。
     */
    private String assistantContent(ChatResponse chatResponse) {
        if (chatResponse != null && chatResponse.getResult() != null && chatResponse.getResult().getOutput() != null) {
            return chatResponse.getResult().getOutput().getContent();
        }
        return "";
    }

    /**
     * 校验 Agent 定义是否存在且处于启用状态，并返回完整 Agent 配置。
     */
    private AgentDefinition ensureAgentDefinition(Integer agentId) {
        if (agentId == null) {
            throw new BusinessException("agentId 不能为空");
        }
        AgentDefinition agent = agentDefinitionMapper.selectById(agentId);
        if (agent == null && Integer.valueOf(DEFAULT_AGENT_ID).equals(agentId)) {
            agent = agentDefinitionMapper.selectOne(
                    new QueryWrapper<AgentDefinition>().eq("code", DEFAULT_AGENT_CODE));
        }
        if (agent == null || !Integer.valueOf(ACTIVE_STATUS).equals(agent.getStatus())) {
            throw new BusinessException("Agent 不存在或已停用");
        }
        agent.setEnabledTools(resolveEnabledTools(agent, UserContext.getCurrentRoleCode(), objectMapper));
        return agent;
    }

    /** Same policy for a live session and a read-only admin preview. Never mutate the saved definition. */
    public static String resolveEnabledTools(AgentDefinition agent, String role, ObjectMapper mapper) {
        if ("student".equals(role)) return NO_AGENT_TOOLS;
        String configured = agent.getEnabledTools();
        if (!(isDefaultAgent(agent) || "teacher_assistant".equals(agent.getCode())
                || "admin_assistant".equals(agent.getCode()))) return configured;
        if (configured == null || configured.trim().isEmpty()) return DEFAULT_AGENT_ENABLED_TOOLS;
        var enabled = new ArrayList<>(new AgentConfigurationParser(mapper).parseEnabledTools(configured));
        if (enabled.contains("learning_analysis_report")) return configured;
        enabled.add("learning_analysis_report");
        return mapper.valueToTree(enabled).toString();
    }

    private boolean canUseAgentTools() {
        return !"student".equals(UserContext.getCurrentRoleCode());
    }

    private Duration remainingTimeout(long deadlineNanos) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) {
            throw new ChatModelTimeoutException("Agent 请求已超过总时间预算", null);
        }
        return Duration.ofNanos(remainingNanos);
    }

    private static boolean isDefaultAgent(AgentDefinition agent) {
        return Integer.valueOf(DEFAULT_AGENT_ID).equals(agent.getId())
                || DEFAULT_AGENT_CODE.equals(agent.getCode());
    }

    /**
     * 校验会话是否存在、是否有效以及是否属于当前用户。
     */
    private AgentSession ensureSession(Integer sessionId) {
        if (sessionId == null) {
            throw new BusinessException("sessionId 不能为空");
        }
        AgentSession session = sessionMapper.selectById(sessionId);
        if (session == null || !Integer.valueOf(ACTIVE_STATUS).equals(session.getStatus())) {
            throw new BusinessException("Agent 会话不存在");
        }
        ensureSessionOwner(session);
        return session;
    }

    /**
     * 校验当前登录用户只能访问自己的 Agent 会话。
     * <p>
     * AuthInterceptor 会在正常 HTTP 请求中写入 UserContext。
     * 没有登录上下文时保留原有内部调用兼容行为，由上层认证拦截器负责兜底。
     */
    private void ensureSessionOwner(AgentSession session) {
        Integer currentUserId = UserContext.getCurrentUserId();
        if (currentUserId == null) {
            return;
        }
        if (!currentUserId.equals(session.getUserId())) {
            throw new BusinessException("无权限访问该 Agent 会话");
        }
    }

    /**
     * 加载某个会话下的全部历史消息，并按消息 ID 正序返回，保证对话上下文顺序稳定。
     */
    private List<AgentMessage> loadMessages(Integer sessionId) {
        QueryWrapper<AgentMessage> query = new QueryWrapper<>();
        query.eq("session_id", sessionId).orderByAsc("id");
        return messageMapper.selectList(query);
    }

    /**
     * 创建并保存一条会话消息，可用于用户消息、助手回复和失败兜底消息。
     */
    private AgentMessage setMessage(Integer sessionId, String role, String content) {
        return setMessage(sessionId, role, content, null);
    }

    private AgentMessage setMessage(Integer sessionId,
                                    String role,
                                    String content,
                                    AgentPendingActionResponse pendingAction) {
        return setMessage(sessionId, role, content, pendingAction, null);
    }

    private AgentMessage setMessage(Integer sessionId,
                                    String role,
                                    String content,
                                    AgentPendingActionResponse pendingAction,
                                    AgentActionClarificationDraft clarificationDraft) {
        AgentMessage message = new AgentMessage();
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(content == null ? "" : content);
        if (pendingAction != null) {
            message.setToolName("pending_action");
            try {
                message.setToolResult(objectMapper.writeValueAsString(pendingAction));
            } catch (Exception e) {
                log.warn("Failed to serialize pending action for message history: actionId={}",
                        pendingAction.actionId(), e);
            }
        } else if (clarificationDraft != null) {
            message.setToolName(ACTION_CLARIFICATION_TOOL_NAME);
            try {
                message.setToolResult(objectMapper.writeValueAsString(clarificationDraft));
            } catch (Exception e) {
                log.warn("Failed to serialize action clarification draft: actionCode={}",
                        clarificationDraft.actionCode(), e);
            }
        }
        message.setCreateTime(LocalDateTime.now());
        messageMapper.insert(message);
        return message;
    }

    private AgentActionClarificationDraft readActiveClarificationDraft(List<AgentMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        AgentMessage latest = messages.get(messages.size() - 1);
        if (latest == null
                || !"assistant".equals(latest.getRole())
                || !ACTION_CLARIFICATION_TOOL_NAME.equals(latest.getToolName())
                || isBlank(latest.getToolResult())) {
            return null;
        }
        try {
            AgentActionClarificationDraft draft = objectMapper.readValue(
                    latest.getToolResult(), AgentActionClarificationDraft.class);
            return draft.isExpired() || isBlank(draft.actionCode()) ? null : draft;
        } catch (Exception e) {
            log.warn("Failed to read action clarification draft: messageId={}", latest.getId(), e);
            return null;
        }
    }

    private boolean isClarificationCancellation(String content) {
        String value = content == null ? "" : content.trim().replaceAll("[，。！？!?,；;\\s]", "");
        return value.equals("取消")
                || value.equals("算了")
                || value.equals("不用了")
                || value.equals("停止")
                || value.equals("放弃")
                || value.equals("取消操作")
                || value.equals("取消本次操作");
    }

    /**
     * 把数据库消息实体转换成前端接口响应 DTO。
     */
    private AgentMessageResponse toMessageResponse(AgentMessage message) {
        AgentMessageResponse response = new AgentMessageResponse();
        AgentPendingActionResponse pendingAction = readPendingAction(message);
        response.setId(message.getId());
        response.setSessionId(message.getSessionId());
        response.setRole(message.getRole());
        if ("learning_analysis_report".equals(message.getToolName())) response.setReportId(message.getToolResult());
        response.setContent(isPendingActionMessage(message) && pendingAction == null
                ? "动作已结束"
                : message.getContent());
        response.setPendingAction(pendingAction);
        response.setCreateTime(message.getCreateTime());
        var evidence = readKnowledgeEvidence(message);
        response.setCitations(evidence.citations());
        response.setRetrievalMode(evidence.mode());
        response.setKnowledgeStatus(evidence.status());
        response.setKnowledgeWarning(evidence.warning());
        return response;
    }

    private KnowledgeContextProvider.Retrieval readKnowledgeEvidence(AgentMessage message) {
        if (message == null || !"native_rag".equals(message.getToolName()) || isBlank(message.getToolResult())) {
            return KnowledgeContextProvider.Retrieval.empty();
        }
        KnowledgeContextProvider.Retrieval evidence;
        try {
            evidence = objectMapper.readValue(message.getToolResult(), KnowledgeContextProvider.Retrieval.class);
        } catch (Exception error) {
            return new KnowledgeContextProvider.Retrieval("", List.of(), "unknown", "EVIDENCE_UNAVAILABLE",
                    "历史来源记录无法读取");
        }
        promptAssembler.requireReadableEvidence(evidence);
        return evidence;
    }

    private boolean isPendingActionMessage(AgentMessage message) {
        return message != null && "pending_action".equals(message.getToolName());
    }

    private AgentPendingActionResponse readPendingAction(AgentMessage message) {
        if (message == null
                || !"pending_action".equals(message.getToolName())
                || isBlank(message.getToolResult())) {
            return null;
        }
        try {
            AgentPendingActionResponse response = objectMapper.readValue(
                    message.getToolResult(), AgentPendingActionResponse.class);
            if (pendingActionStore == null || isBlank(response.actionId())) {
                return response;
            }
            Optional<AgentPendingAction> stored = pendingActionStore.findById(response.actionId());
            if (stored.isEmpty() || stored.get().isExpired(LocalDateTime.now())) {
                return null;
            }
            return response;
        } catch (Exception e) {
            log.warn("Failed to read pending action from message history: messageId={}", message.getId(), e);
            return null;
        }
    }

    /**
     * 当会话仍是默认标题时，用第一条用户消息生成最多 24 个字符的会话标题。
     */
    private void ensureSessionTitle(AgentSession session, String content) {
        if (session == null || !"新会话".equals(session.getTitle())) {
            return;
        }

        // 标题来自用户首条消息，过长时截断，最终为空则继续使用默认标题。
        String title = content == null ? "新会话" : content.trim();
        if (title.length() > 24) {
            title = title.substring(0, 24);
        }
        session.setTitle(firstNotBlank(title, "新会话"));
        session.setUpdateTime(LocalDateTime.now());
        sessionMapper.updateById(session);
    }

    /**
     * 刷新会话更新时间，用于让最近对话在列表中排到更靠前的位置。
     */
    private void touchSession(Integer sessionId) {
        AgentSession session = sessionMapper.selectById(sessionId);
        if (session != null) {
            session.setUpdateTime(LocalDateTime.now());
            sessionMapper.updateById(session);
        }
    }

    /**
     * 确定会话创建人：优先使用登录上下文中的用户 ID，没有上下文时兼容请求体传入的 userId。
     */
    private Integer currentUserId(AgentSessionCreateRequest request) {
        Integer currentUserId = UserContext.getCurrentUserId();
        if (currentUserId != null) {
            return currentUserId;
        }
        return request == null ? null : request.getUserId();
    }

    /**
     * 返回第一个非空白字符串；主值为空时使用兜底值。
     */
    private String firstNotBlank(String value, String fallback) {
        return isBlank(value) ? fallback : value.trim();
    }

    /**
     * 判断字符串是否为 null 或只包含空白字符。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
