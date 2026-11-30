package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.CreateWorkItemLinkRequest;
import com.eclectics.worksync.workitems.dto.WorkItemLinkResponse;
import com.eclectics.worksync.workitems.entity.WorkItemLinkType;
import com.eclectics.worksync.workitems.service.WorkItemRelationshipService;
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
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class WorkItemLinkControllerTests {

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private WorkItemRelationshipService relationshipService;

    @InjectMocks
    private WorkItemLinkController linkController;

    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID sourceId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();
    private final UUID linkId = UUID.randomUUID();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "manager@example.com");
        auth = new UsernamePasswordAuthenticationToken(principal, null);
        SecurityContextHolder.getContext().setAuthentication(auth);

        mockMvc = MockMvcBuilders
                .standaloneSetup(linkController)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new WorkItemExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST returns 201 Created when link is created successfully")
    void createLink_authenticated_returns201() throws Exception {
        CreateWorkItemLinkRequest request = new CreateWorkItemLinkRequest(
                targetId, WorkItemLinkType.BLOCKS);

        WorkItemLinkResponse mockResponse = new WorkItemLinkResponse(
                linkId, projectId, sourceId, targetId, 
                WorkItemLinkType.BLOCKS, Instant.now()
        );

        when(relationshipService.createLink(
                eq(projectId), eq(actorId), eq(sourceId), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items/{workItemId}/links",
                projectId, sourceId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(linkId.toString()))
                .andExpect(jsonPath("$.linkType").value("BLOCKS"));
    }

    @Test
    @DisplayName("POST returns 401 Unauthorized when caller is unauthenticated")
    void createLink_unauthenticated_returns401() throws Exception {
        SecurityContextHolder.clearContext();

        CreateWorkItemLinkRequest request = new CreateWorkItemLinkRequest(
                targetId, WorkItemLinkType.BLOCKS);

        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items/{workItemId}/links",
                projectId, sourceId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST returns 400 Bad Request when targetId is null")
    void createLink_nullTargetId_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/work-items/{workItemId}/links",
                projectId, sourceId)
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetId\": null, \"linkType\": \"BLOCKS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORK_ITEM_REQUEST"));
    }

    @Test
    @DisplayName("GET returns 200 OK with list of work item links")
    void getLinks_authenticated_returns200() throws Exception {
        WorkItemLinkResponse mockResponse = new WorkItemLinkResponse(
                linkId, projectId, sourceId, targetId, 
                WorkItemLinkType.RELATES_TO, Instant.now()
        );

        when(relationshipService.getLinksForWorkItem(projectId, actorId, sourceId))
                .thenReturn(List.of(mockResponse));

        mockMvc.perform(get("/api/v1/projects/{projectId}/work-items/{workItemId}/links",
                projectId, sourceId)
                .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(linkId.toString()))
                .andExpect(jsonPath("$[0].linkType").value("RELATES_TO"));
    }

    @Test
    @DisplayName("DELETE returns 204 No Content when link is deleted")
    void deleteLink_authenticated_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/projects/{projectId}/work-items/{workItemId}/links/{linkId}",
                projectId, sourceId, linkId)
                .principal(auth))
                .andExpect(status().isNoContent());

        verify(relationshipService).deleteLink(projectId, actorId, linkId);
    }
}