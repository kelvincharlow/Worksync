package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.*;
public record ProjectPreferenceFields(PreferenceView preferredView,PreferenceLandingPage landingPage,
 ProjectPreferenceFilters filters,PreferenceSort sort,PreferenceGroup groupBy) { }
