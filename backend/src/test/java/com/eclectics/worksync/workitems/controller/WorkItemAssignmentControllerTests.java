package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.AssignWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.service.WorkItemAssignmentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WorkItemAssignmentControllerTests {

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private WorkItemAssignmentService assignmentService;

    @InjectMocks
    private WorkItemAssignmentController assignmentController;

    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID workItemId = UUID.randomUUID();
    private final UUID targetAssigneeId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "manager@example.com");
        auth = new UsernamePasswordAuthenticationToken(principal, null);
        SecurityContextHolder.getContext().setAuthentication(auth);

        mockMvc = MockMvcBuilders
                .standaloneSetup(assignmentController)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new WorkItemExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("PATCH returns 200 OK when authenticated and assignment succeeds")
    void assignWorkItem_authenticated_returns200() throws Exception {
        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        WorkItemResponse mockResponse = new WorkItemResponse(
                workItemId, projectId, WorkItemType.TASK,
                "Backend Task", "Description",
                WorkItemStatus.TODO, WorkItemPriority.HIGH,
                actorId, targetAssigneeId, null,
                Instant.now(), Instant.now()
        );

        when(assignmentService.assignWorkItem(
                eq(projectId), eq(actorId), eq(workItemId), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/work-items/{workItemId}/assignee",
                projectId, workItemId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(workItemId.toString()))
                .andExpect(jsonPath("$.assigneeId").value(targetAssigneeId.toString()));
    }

    @Test
    @DisplayName("PATCH returns 401 Unauthorized when unauthenticated")
    void assignWorkItem_unauthenticated_returns401() throws Exception {
        SecurityContextHolder.clearContext();

        AssignWorkItemRequest request = new AssignWorkItemRequest(targetAssigneeId);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/work-items/{workItemId}/assignee",
                projectId, workItemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PATCH returns 400 Bad Request when assigneeId is null")
    void assignWorkItem_nullAssigneeId_returns400() throws Exception {
        mockMvc.perform(patch("/api/v1/projects/{projectId}/work-items/{workItemId}/assignee",
                projectId, workItemId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\": null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORK_ITEM_REQUEST"));
    }
}