package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.projects.exception.ProjectAccessDeniedException;
import com.eclectics.worksync.workitems.dto.ClientWorkProgressSummary;
import com.eclectics.worksync.workitems.dto.WorkItemSummaryResponse;
import com.eclectics.worksync.workitems.service.WorkItemSummaryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WorkItemSummaryControllerTests {

    private MockMvc mockMvc;

    @Mock
    private WorkItemSummaryService workItemSummaryService;

    @InjectMocks
    private WorkItemSummaryController workItemSummaryController;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "user@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        mockMvc = MockMvcBuilders.standaloneSetup(workItemSummaryController)
                .setControllerAdvice(new WorkItemExceptionHandler())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return parameter.getParameterType().equals(WorkSyncPrincipal.class);
                    }

                    @Override
                    public Object resolveArgument(
                            MethodParameter parameter,
                            ModelAndViewContainer mavContainer,
                            NativeWebRequest webRequest,
                            WebDataBinderFactory binderFactory) {
                        return SecurityContextHolder.getContext().getAuthentication().getPrincipal();
                    }
                })
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getProjectWorkSummary_authorized_returns200() throws Exception {
        WorkItemSummaryResponse response = new WorkItemSummaryResponse(
                projectId, 10, 3, 4, 1, 2, 1, 3, 4, 2);

        when(workItemSummaryService.getProjectSummary(projectId, actorId)).thenReturn(response);

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-summary", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.totalItems").value(10))
                .andExpect(jsonPath("$.bugCount").value(2));
    }

    @Test
    void getProjectWorkSummary_forbidden_returns403() throws Exception {
        when(workItemSummaryService.getProjectSummary(projectId, actorId))
                .thenThrow(new ProjectAccessDeniedException());

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-summary", projectId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void getClientDeliveryProgress_authorized_returns200() throws Exception {
        ClientWorkProgressSummary response = new ClientWorkProgressSummary(
                projectId, 8, 4, 2, 50.0);

        when(workItemSummaryService.getClientSafeSummary(projectId, actorId)).thenReturn(response);

        mockMvc.perform(get("/api/v1/projects/{projectId}/delivery-progress", projectId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.totalDeliverables").value(8))
                .andExpect(jsonPath("$.completedDeliverables").value(4))
                .andExpect(jsonPath("$.inProgressDeliverables").value(2))
                .andExpect(jsonPath("$.progressPercentage").value(50.0));
    }

    @Test
    void getClientDeliveryProgress_forbidden_returns403() throws Exception {
        when(workItemSummaryService.getClientSafeSummary(projectId, actorId))
                .thenThrow(new ProjectAccessDeniedException());

        mockMvc.perform(get("/api/v1/projects/{projectId}/delivery-progress", projectId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
}
