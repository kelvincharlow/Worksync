package com.eclectics.worksync.projects.entity;

import com.eclectics.worksync.projects.dto.CreateProjectRequest;
import jakarta.validation.Validation;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.assertj.core.api.Assertions.*;

class ProjectCorePolicyTests {
    Project project() { return new Project(UUID.randomUUID(),"Policy",null,null,null,null,null,null,null); }
    @Test void legacyConstructorDefaultsToSimpleAndCoreTypes() {
        var p=project();assertThat(p.getMethodology()).isEqualTo(ProjectMethodology.SIMPLE_TASKING);
        assertThat(p.getEnabledWorkTypes()).containsExactlyInAnyOrder(ProjectWorkType.TASK,ProjectWorkType.BUG);
        assertThat(p.getEnabledViews()).isEmpty();
    }
    @Test void modelRejectsCoreRemovalBeforeChangingAnyCollection() {
        var p=project();p.updateConfiguration(Set.of(ProjectOptionalView.LIST),null);
        assertThatThrownBy(()->p.updateConfiguration(Set.of(ProjectOptionalView.BOARD),Set.of(ProjectWorkType.TASK)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(p.getEnabledViews()).containsExactly(ProjectOptionalView.LIST);
        assertThat(p.getEnabledWorkTypes()).containsExactlyInAnyOrder(ProjectWorkType.TASK,ProjectWorkType.BUG);
    }
    @Test void optionalSelectionsAndOmittedFieldsAreIndependent() {
        var p=project();p.updateConfiguration(Set.of(ProjectOptionalView.BOARD),Set.of(ProjectWorkType.TASK,ProjectWorkType.BUG,ProjectWorkType.EPIC,ProjectWorkType.STORY));
        p.updateConfiguration(null,Set.of(ProjectWorkType.TASK,ProjectWorkType.BUG));
        assertThat(p.getEnabledViews()).containsExactly(ProjectOptionalView.BOARD);
        p.updateConfiguration(Set.of(),null);
        assertThat(p.getEnabledWorkTypes()).containsExactlyInAnyOrder(ProjectWorkType.TASK,ProjectWorkType.BUG);
    }
    @ParameterizedTest @EnumSource(ProjectMethodology.class)
    void JavaCallersCannotBypassSupportedMethodology(ProjectMethodology methodology) {
        var request=new CreateProjectRequest("Policy",null,null,null,null,null,null,null,methodology);
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request).isEmpty()).isEqualTo(methodology.isSupported());
        }
        if(!methodology.isSupported())assertThatThrownBy(()->new Project(UUID.randomUUID(),"Policy",null,null,null,null,null,null,null,methodology))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void methodologyCannotBeChangedByPublicSetterOrJpaUpdate() throws Exception {
        assertThat(Project.class.getMethods()).noneMatch(m->m.getName().equals("setMethodology"));
        assertThat(Project.class.getDeclaredField("methodology").getAnnotation(jakarta.persistence.Column.class).updatable()).isFalse();
    }
}
