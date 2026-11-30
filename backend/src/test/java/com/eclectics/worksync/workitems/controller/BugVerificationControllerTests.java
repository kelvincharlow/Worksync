package com.eclectics.worksync.workitems.controller;

import com.eclectics.worksync.auth.security.WorkSyncPrincipal;
import com.eclectics.worksync.workitems.dto.AssignBugVerifierRequest;
import com.eclectics.worksync.workitems.dto.BugResponse;
import com.eclectics.worksync.workitems.dto.VerifyBugRequest;
import com.eclectics.worksync.workitems.entity.BugSeverity;
import com.eclectics.worksync.workitems.entity.BugVerification;
import com.eclectics.worksync.workitems.entity.WorkItemPriority;
import com.eclectics.worksync.workitems.entity.WorkItemStatus;
import com.eclectics.worksync.workitems.exception.InvalidBugVerifierException;
import com.eclectics.worksync.workitems.service.BugVerificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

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
class BugVerificationControllerTests {

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private BugVerificationService bugVerificationService;
    @InjectMocks private BugVerificationController controller;

    private final UUID projectId = UUID.randomUUID();
    private final UUID bugId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        WorkSyncPrincipal principal = new WorkSyncPrincipal(actorId, "qa@example.com");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null));

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new WorkItemExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void designateVerifier_returns200And400WhenSameAsFixer() throws Exception {
        UUID verifierId = UUID.randomUUID();
        BugResponse res = new BugResponse(
                bugId, projectId, "Bug", null, WorkItemStatus.READY_FOR_VERIFICATION, WorkItemPriority.HIGH,
                BugSeverity.HIGH, "API", "Steps", "Exp", "Act", "ACCEPTED", null,
                actorId, UUID.randomUUID(), verifierId, null, Instant.now(), Instant.now());

        when(bugVerificationService.designateVerifier(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenReturn(res);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/bugs/{bugId}/verifier", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignBugVerifierRequest(verifierId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verifierId").value(verifierId.toString()));

        when(bugVerificationService.designateVerifier(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenThrow(new InvalidBugVerifierException("The verifier cannot be the same user as the fixer"));

        mockMvc.perform(patch("/api/v1/projects/{projectId}/bugs/{bugId}/verifier", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AssignBugVerifierRequest(verifierId))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BUG_VERIFIER"));
    }

    @Test
    void verifyBugAndListAttempts_return200() throws Exception {
        BugResponse closed = new BugResponse(
                bugId, projectId, "Bug", null, WorkItemStatus.CLOSED, WorkItemPriority.HIGH,
                BugSeverity.HIGH, "API", "Steps", "Exp", "Act", "ACCEPTED", null,
                actorId, UUID.randomUUID(), actorId, null, Instant.now(), Instant.now());

        when(bugVerificationService.verifyBug(eq(projectId), eq(bugId), eq(actorId), any()))
                .thenReturn(closed);

        mockMvc.perform(post("/api/v1/projects/{projectId}/bugs/{bugId}/verification", projectId, bugId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new VerifyBugRequest("PASS", "Looks good"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        when(bugVerificationService.getVerificationAttempts(projectId, actorId, bugId))
                .thenReturn(List.of(new BugVerification(UUID.randomUUID(), bugId, actorId, "PASS", "Looks good")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/bugs/{bugId}/verifications", projectId, bugId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].result").value("PASS"));
    }
}
