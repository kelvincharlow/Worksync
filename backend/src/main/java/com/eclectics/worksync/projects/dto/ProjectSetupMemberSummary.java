package com.eclectics.worksync.projects.dto;

import java.util.UUID;

public record ProjectSetupMemberSummary(
        UUID userId,
        String displayName,
        String role,
        String responsibility,
        boolean owner) {
}
