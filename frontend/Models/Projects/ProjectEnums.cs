namespace Worksync.Frontend.Models.Projects;

public enum ProjectRole
{
    MANAGER,
    MEMBER,
    VIEWER
}

public enum ProjectResponsibility
{
    TECHNICAL_LEAD,
    DEVELOPER,
    QA_TESTER
}

public enum ProjectStatus
{
    ACTIVE,
    ARCHIVED
}

public enum WorkApproach
{
    Simple,
    Kanban
}

public enum ProjectAction
{
    VERIFY_DESIGNATED_BUG,
    VIEW_INTERNAL_WORK,
    VIEW_DELIVERY,
    CREATE_EPIC,
    CREATE_STORY,
    CREATE_TASK,
    UPDATE_ASSIGNED_WORK,
    ASSIGN_WORK,
    REPORT_BUG,
    TRIAGE_BUG,
    DESIGNATE_BUG_VERIFIER,
    VIEW_PROJECT, VIEW_PROJECT_TEAM, UPDATE_PROJECT_DETAILS, SELECT_ELIGIBLE_USERS,
    ADD_PROJECT_MEMBER, ADD_PROJECT_MANAGER, TRANSFER_PROJECT_OWNERSHIP,
    VIEW_PROJECT_CONFIGURATION, UPDATE_PROJECT_CONFIGURATION, VIEW_PROJECT_MILESTONES,
    CREATE_PROJECT_MILESTONE, UPDATE_PROJECT_MILESTONE, ARCHIVE_PROJECT,
    VIEW_PROJECT_PREFERENCES, UPDATE_PROJECT_PREFERENCES
}

public enum EffectiveWorkspaceRole
{
    None,
    Owner,
    Manager,
    TechnicalLead,
    Developer,
    QaTester,
    Viewer
}