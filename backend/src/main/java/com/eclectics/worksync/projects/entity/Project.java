package com.eclectics.worksync.projects.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

/** Projects persistence only. User references are UUIDs, never cross-domain JPA entities. */
@Entity
@Table(name = "projects")
public class Project {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;
    @NotNull @Column(name = "creator_user_id", nullable = false, updatable = false)
    private UUID creatorUserId;
    @Column(name = "owner_user_id")
    private UUID ownerUserId;
    @NotBlank @Size(max = 200) @Column(nullable = false, length = 200)
    private String name;
    @Column(columnDefinition = "text") private String description;
    @Column(columnDefinition = "text") private String requirements;
    @Column(columnDefinition = "text") private String scope;
    @Column(columnDefinition = "text") private String deliverables;
    @Column(name = "success_criteria", columnDefinition = "text") private String successCriteria;
    @Column(name = "start_date") private LocalDate startDate;
    @Column(name = "due_date") private LocalDate dueDate;
    @NotNull @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    private ProjectStatus status = ProjectStatus.ACTIVE;
    @NotNull @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, updatable = false)
    private ProjectMethodology methodology = ProjectMethodology.SIMPLE_TASKING;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @ElementCollection @CollectionTable(name="project_enabled_views", joinColumns=@JoinColumn(name="project_id"))
    @Enumerated(EnumType.STRING) @Column(name="view", nullable=false, length=16)
    private Set<ProjectOptionalView> enabledViews = new HashSet<>();
    @ElementCollection @CollectionTable(name="project_enabled_work_types", joinColumns=@JoinColumn(name="project_id"))
    @Enumerated(EnumType.STRING) @Column(name="work_type", nullable=false, length=16)
    private Set<ProjectWorkType> enabledWorkTypes = new HashSet<>();

    public Set<ProjectOptionalView> getEnabledViews() { return Set.copyOf(enabledViews); }
    public Set<ProjectWorkType> getEnabledWorkTypes() { return Set.copyOf(enabledWorkTypes); }
    /** Project-wide creation and presentation settings; never role grants. */
    public void updateConfiguration(Set<ProjectOptionalView> views, Set<ProjectWorkType> types) {
        // Validate before changing either collection, including direct non-HTTP callers.
        requireCoreWorkTypes(types);
        if (views != null) { enabledViews.clear(); enabledViews.addAll(views); }
        if (types != null) { enabledWorkTypes.clear(); enabledWorkTypes.addAll(types); }
    }
    public static void requireCoreWorkTypes(Set<ProjectWorkType> types) {
        if (types != null && !types.containsAll(Set.of(ProjectWorkType.TASK, ProjectWorkType.BUG))) {
            throw new IllegalArgumentException("TASK and BUG are required");
        }
    }
    protected Project() { }

    /** Only the authorized creation transaction may pair this with its initial MANAGER membership. */
    public Project(UUID creatorUserId, String name, String description, String requirements,
            String scope, String deliverables, String successCriteria, LocalDate startDate, LocalDate dueDate) {
        this(creatorUserId, name, description, requirements, scope, deliverables, successCriteria,
                startDate, dueDate, ProjectMethodology.SIMPLE_TASKING);
    }

    public Project(UUID creatorUserId, String name, String description, String requirements,
            String scope, String deliverables, String successCriteria, LocalDate startDate, LocalDate dueDate,
            ProjectMethodology methodology) {
        if (methodology == null || !methodology.isSupported()) throw new IllegalArgumentException("Unsupported project methodology");
        this.methodology = methodology;
        enabledWorkTypes.addAll(Set.of(ProjectWorkType.TASK, ProjectWorkType.BUG));
        this.creatorUserId = Objects.requireNonNull(creatorUserId);
        this.ownerUserId = creatorUserId;
        this.name = name;
        this.description = description;
        this.requirements = requirements;
        this.scope = scope;
        this.deliverables = deliverables;
        this.successCriteria = successCriteria;
        this.startDate = startDate;
        this.dueDate = dueDate;
        if (!isDateRangeValid()) throw new IllegalArgumentException("Invalid project date range");
    }

    public static Project pendingSetup(UUID creatorUserId, String name, String description, String requirements,
            String scope, String deliverables, String successCriteria, LocalDate startDate, LocalDate dueDate,
            ProjectMethodology methodology) {
        Project project = new Project(creatorUserId, name, description, requirements, scope, deliverables,
                successCriteria, startDate, dueDate, methodology);
        project.ownerUserId = null;
        project.status = ProjectStatus.PENDING_SETUP;
        return project;
    }

    /** Called only by the locked administrator service after validating target MANAGER eligibility. */
    public void appointOwner(UUID newOwnerUserId) {
        Objects.requireNonNull(newOwnerUserId, "New Owner is required");
        if (ownerUserId != null || (status != ProjectStatus.PENDING_SETUP && status != ProjectStatus.CANCELLED)) {
            throw new IllegalStateException("Owner appointment requires an ownerless pending or cancelled project");
        }
        ownerUserId = newOwnerUserId;
    }

    /** Called only by the locked administrator service after validating target MANAGER eligibility. */
    public void transferOwnership(UUID newOwnerUserId) {
        Objects.requireNonNull(newOwnerUserId,"New Owner is required");
        if(ownerUserId == null || newOwnerUserId.equals(ownerUserId)) throw new IllegalArgumentException("Different Owner required");
        ownerUserId=newOwnerUserId;
    }

    public void cancelSetup() {
        if (status != ProjectStatus.PENDING_SETUP) throw new IllegalStateException("Only pending setup can be cancelled");
        status = ProjectStatus.CANCELLED;
    }

    public void activateSetup() {
        if (status != ProjectStatus.PENDING_SETUP || ownerUserId == null) {
            throw new IllegalStateException("Activation requires a pending project with an Owner");
        }
        status = ProjectStatus.ACTIVE;
    }

    /** One-way lifecycle change; authorization and locks belong to ProjectArchiveService. */
    public void archive() {
        if(status!=ProjectStatus.ACTIVE)throw new com.eclectics.worksync.projects.exception.ProjectArchivedException();
        status=ProjectStatus.ARCHIVED;
    }

    /** Controlled brief update only; validate the complete resulting dates before changing any field. */
    public void updateDetails(String name,String description,String requirements,String scope,String deliverables,
            String successCriteria,LocalDate startDate,LocalDate dueDate) {
        if (name==null || name.isBlank() || name.length()>200) throw new IllegalArgumentException("Invalid project name");
        if (startDate!=null && dueDate!=null && startDate.isAfter(dueDate)) throw new IllegalArgumentException("Invalid project date range");
        this.name=name;this.description=description;this.requirements=requirements;this.scope=scope;
        this.deliverables=deliverables;this.successCriteria=successCriteria;this.startDate=startDate;this.dueDate=dueDate;
    }

    @AssertTrue(message = "startDate must not be after dueDate")
    @Transient
    public boolean isDateRangeValid() {
        return startDate == null || dueDate == null || !startDate.isAfter(dueDate);
    }

    @AssertTrue(message = "ACTIVE and ARCHIVED projects require a designated Owner")
    @Transient
    public boolean isOwnerValidForLifecycle() {
        return status != null && ((status != ProjectStatus.ACTIVE && status != ProjectStatus.ARCHIVED) || ownerUserId != null);
    }

    @PrePersist private void insertTimestamps() { createdAt = updatedAt = Instant.now(); }
    @PreUpdate private void updateTimestamp() { updatedAt = Instant.now(); }

    // No general owner/status setters; lifecycle changes use controlled operations.
    public UUID getId() { return id; }
    public UUID getCreatorUserId() { return creatorUserId; }
    public UUID getOwnerUserId() { return ownerUserId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getRequirements() { return requirements; }
    public String getScope() { return scope; }
    public String getDeliverables() { return deliverables; }
    public String getSuccessCriteria() { return successCriteria; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getDueDate() { return dueDate; }
    public ProjectStatus getStatus() { return status; }
    public ProjectMethodology getMethodology() { return methodology; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
