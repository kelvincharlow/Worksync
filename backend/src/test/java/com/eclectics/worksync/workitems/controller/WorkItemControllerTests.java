package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.CreateSubtaskRequest;
import com.eclectics.worksync.workitems.dto.CreateWorkItemRequest;
import com.eclectics.worksync.workitems.dto.WorkItemPageResponse;
import com.eclectics.worksync.workitems.dto.WorkItemResponse;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.entity.WorkItemType;
import com.eclectics.worksync.workitems.exception.WorkItemNotFoundException;
import com.eclectics.worksync.workitems.service.WorkItemService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WorkItemControllerTests {

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private com.eclectics.worksync.workitems.service.PersonalWorkQueueService queues;
    @Mock
    private WorkItemService workItemService;

    @InjectMocks
    private WorkItemController workItemController;

    private final UUID actorId = UUID.randomUUID();
    private Authentication auth;

    private final HandlerMethodArgumentResolver pageableResolver = 
            new HandlerMethodArgumentResolver() {
        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return Pageable.class.isAssignableFrom(parameter.getParameterType());
        }

        @Override
        public Object resolveArgument(MethodParameter parameter,
                                      ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest,
                                      WebDataBinderFactory binderFactory) {
            return PageRequest.of(0, 20);
        }
    };

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "user@example.com");
        auth = new UsernamePasswordAuthenticationToken(principal, null);
        SecurityContextHolder.getContext().setAuthentication(auth);

        mockMvc = MockMvcBuilders
                .standaloneSetup(workItemController)
                .setCustomArgumentResolvers(
                        new AuthenticationPrincipalArgumentResolver(),
                        pageableResolver
                )
                .setControllerAdvice(new WorkItemExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST returns 201 Created when authenticated and request is valid")
    void createWorkItem_validRequest_returns201() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID workItemId = UUID.randomUUID();

        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.STORY,
                "Valid Title",
                "Description",
                WorkItemPriority.HIGH,
                null, null, null
        );

        WorkItemResponse mockResponse = new WorkItemResponse(
                workItemId, projectId, WorkItemType.STORY,
                "Valid Title", "Description",
                WorkItemStatus.TODO, WorkItemPriority.HIGH,
                actorId, null, null,
                Instant.now(), Instant.now()
        );

        when(workItemService.createWorkItem(eq(projectId), eq(actorId), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items", projectId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(workItemId.toString()))
                .andExpect(jsonPath("$.title").value("Valid Title"))
                .andExpect(jsonPath("$.status").value("TODO"));
    }

    @Test
    @DisplayName("POST /{workItemId}/subtasks returns 201 Created when subtask is valid")
    void createSubtask_validRequest_returns201() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID subtaskId = UUID.randomUUID();

        CreateSubtaskRequest request = new CreateSubtaskRequest(
                "Subtask Title", "Details", WorkItemPriority.MEDIUM, null
        );

        WorkItemResponse mockResponse = new WorkItemResponse(
                subtaskId, projectId, WorkItemType.TASK,
                "Subtask Title", "Details",
                WorkItemStatus.TODO, WorkItemPriority.MEDIUM,
                actorId, null, parentId,
                Instant.now(), Instant.now()
        );

        when(workItemService.createSubtask(eq(projectId), eq(actorId), eq(parentId), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items/{workItemId}/subtasks",
                projectId, parentId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(subtaskId.toString()))
                .andExpect(jsonPath("$.parentId").value(parentId.toString()))
                .andExpect(jsonPath("$.type").value("TASK"));
    }

    @Test
    @DisplayName("POST returns 401 Unauthorized when caller is unauthenticated")
    void createWorkItem_unauthenticated_returns401() throws Exception {
        SecurityContextHolder.clearContext();

        UUID projectId = UUID.randomUUID();
        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.TASK, "Some Task", null, null, null, null, null
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST returns 400 Bad Request when title is blank")
    void createWorkItem_blankTitle_returns400() throws Exception {
        UUID projectId = UUID.randomUUID();

        CreateWorkItemRequest request = new CreateWorkItemRequest(
                WorkItemType.TASK,
                "   ",
                "Details",
                WorkItemPriority.LOW,
                null, null, null
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items", projectId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORK_ITEM_REQUEST"));
    }

    @Test
    @DisplayName("GET returns 200 OK with work item details when authenticated")
    void getWorkItem_found_returns200() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID workItemId = UUID.randomUUID();

        WorkItemResponse mockResponse = new WorkItemResponse(
                workItemId, projectId, WorkItemType.TASK,
                "Task 1", "Desc",
                WorkItemStatus.TODO, WorkItemPriority.MEDIUM,
                actorId, null, null,
                Instant.now(), Instant.now()
        );

        when(workItemService.getWorkItem(projectId, actorId, workItemId))
                .thenReturn(mockResponse);

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-items/{workItemId}",
                projectId, workItemId)
                .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(workItemId.toString()))
                .andExpect(jsonPath("$.title").value("Task 1"));
    }

    @Test
    @DisplayName("GET returns 404 Not Found when work item does not exist")
    void getWorkItem_notFound_returns404() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID nonExistentId = UUID.randomUUID();

        when(workItemService.getWorkItem(projectId, actorId, nonExistentId))
                .thenThrow(new WorkItemNotFoundException(nonExistentId));

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-items/{workItemId}",
                projectId, nonExistentId)
                .principal(auth))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WORK_ITEM_NOT_FOUND"));
    }

    @Test
    @DisplayName("GET returns 200 OK with paginated WorkItemPageResponse")
    void getWorkItems_returnsPaginatedResponse() throws Exception {
        UUID projectId = UUID.randomUUID();
        WorkItemResponse mockItem = new WorkItemResponse(
                UUID.randomUUID(), projectId, WorkItemType.TASK,
                "Task 1", null, WorkItemStatus.TODO, WorkItemPriority.LOW,
                actorId, null, null, Instant.now(), Instant.now()
        );

        WorkItemPageResponse mockPage = new WorkItemPageResponse(
                List.of(mockItem), 0, 20, 1, 1, true
        );

        when(queues.work(eq(projectId), eq(actorId), any(), any(), eq(false), eq(false), eq(true), any()))
                .thenReturn(mockPage);

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-items", projectId)
                .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Task 1"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.last").value(true));
    }
}