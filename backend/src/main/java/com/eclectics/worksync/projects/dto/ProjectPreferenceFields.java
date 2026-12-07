package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.*;
public record ProjectPreferenceFields(PreferenceView preferredView,PreferenceLandingPage landingPage,
 ProjectPreferenceFilters filters,PreferenceSort sort,PreferenceGroup groupBy,PreferenceCardPalette cardPalette,PreferenceDensity density) {
 public ProjectPreferenceFields(PreferenceView view,PreferenceLandingPage landing,ProjectPreferenceFilters filters,PreferenceSort sort,PreferenceGroup group){this(view,landing,filters,sort,group,PreferenceCardPalette.DEFAULT,PreferenceDensity.COMPACT);}
}
