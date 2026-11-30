package com.eclectics.worksync.projects.dto;
import com.eclectics.worksync.projects.entity.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectPreferenceFilters(PreferenceWorkType type,PreferenceWorkStatus status,
 PreferenceBugStatus bugStatus,PreferencePriority priority,Boolean assignedToMe) {
 public static ProjectPreferenceFilters empty(){return new ProjectPreferenceFilters(null,null,null,null,null);}
 public void validate(){
  if(status!=null && (bugStatus!=null || type==PreferenceWorkType.BUG)
   || bugStatus!=null && type!=null && type!=PreferenceWorkType.BUG)
   throw new IllegalArgumentException("Invalid preference filter combination");
 }
}
