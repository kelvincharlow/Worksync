package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.BugHistoryResponse;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.ReportBugRequest;
import com.eclectics.worksync.workitems.dto.SubmitBugFixRequest;
import com.eclectics.worksync.workitems.dto.TriageBugRequest;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.exception.InvalidBugTransitionException;
import com.eclectics.worksync.workitems.service.BugService;
import com.eclectics.worksync.workitems.service.BugTriageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BugControllerTests {

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues;
    @Mock private BugService bugService;
    @Mock private BugTriageService bugTriageService;
    @InjectMocks private BugController bugController;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    private final HandlerMethodArgumentResolver pageableResolver = new HandlerMethodArgumentResolver() {
        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return Pageable.class.isAssignableFrom(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            return PageRequest.of(0, 20);
        }
    };

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "qa@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null));

        mockMvc = MockMvcBuilders.standaloneSetup(bugController)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver(), pageableResolver)
                .setControllerAdvice(new WorkItemExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void reportBug_returns201() throws Exception {
        UUID bugId = UUID.randomUUID();
        ReportBugRequest req = new ReportBugRequest(
                "Crash on save", "Projects", BugSeverity.CRITICAL, "Click save", "Saved", "500 error", WorkItemPriority.HIGH, null);
        BugResponse res = sampleBug(bugId, WorkItemStatus.REPORTED);

        when(bugService.reportBug(eq(projectId), eq(actorId), any())).thenReturn(res);

        mockMvc.perform(post("/api/v1/projects/{projectId}/bugs", projectId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(bugId.toString()))
                .andExpect(jsonPath("$.status").value("REPORTED"));
    }

    @Test
    void getBugs_returns403ForViewer() throws Exception {
        when(queues.bugs(eq(projectId), eq(actorId), any(), eq(false), eq(false), eq(false), eq(false), any()))
                .thenThrow(new ProjectAccessDeniedException());

        mockMvc.perform(get("/api/v1/projects/{projectId}/bugs", projectId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void getBugs_returns200Paged() throws Exception {
        UUID bugId = UUID.randomUUID();
        when(queues.bugs(eq(projectId), eq(actorId), any(), eq(false), eq(false), eq(false), eq(false), any()))
                .thenReturn(new PageImpl<>(List.of(sampleBug(bugId, WorkItemStatus.REPORTED)), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/projects/{projectId}/bugs", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(bugId.toString()));
    }

    @Test
    void triageAndAssignFixer_return200And409OnInvalidTransition() throws Exception {
        UUID bugId = UUID.randomUUID();
        when(bugTriageService.triageBug(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenReturn(sampleBug(bugId, WorkItemStatus.TRIAGE));

        mockMvc.perform(post("/api/v1/projects/{projectId}/bugs/{bugId}/triage", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TriageBugRequest("ACCEPTED", WorkItemPriority.HIGH, "Ok", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TRIAGE"));

        when(bugTriageService.assignFixer(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenThrow(new InvalidBugTransitionException("Invalid state"));

        mockMvc.perform(patch("/api/v1/projects/{projectId}/bugs/{bugId}/assignee", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignWorkItemRequest(UUID.randomUUID()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_BUG_TRANSITION"));
    }

    @Test
    void submitFixAndHistory_return200() throws Exception {
        UUID bugId = UUID.randomUUID();
        when(bugService.submitFix(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenReturn(sampleBug(bugId, WorkItemStatus.READY_FOR_VERIFICATION));

        mockMvc.perform(post("/api/v1/projects/{projectId}/bugs/{bugId}/submit-fix", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmitBugFixRequest("Fixed", "PR-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_VERIFICATION"));

        when(bugService.getBugHistory(projectId, actorId, bugId))
                .thenReturn(List.of(new BugHistoryResponse(
                        UUID.randomUUID(), bugId, actorId, "BUG_REPORTED", null, "REPORTED", null, Instant.now())));

        mockMvc.perform(get("/api/v1/projects/{projectId}/bugs/{bugId}/history", projectId, bugId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("BUG_REPORTED"));
    }

    private BugResponse sampleBug(UUID bugId, WorkItemStatus status) {
        return new BugResponse(
                bugId, projectId, "Crash on save", null, status, WorkItemPriority.HIGH,
                BugSeverity.CRITICAL, "Projects", "Click save", "Saved", "500 error",
                null, null, actorId, null, null, null, Instant.now(), Instant.now());
    }
}
