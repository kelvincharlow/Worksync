package com.eclectics.worksync.projects.dto;
import com.fasterxml.jackson.annotation.*;
import com.eclectics.worksync.projects.entity.MilestoneStatus;
import java.time.LocalDate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
/** Omitted values stay unchanged; explicit nulls are rejected. */
public class UpdateMilestoneRequest {
    private boolean hasTitle,hasDueDate,hasStatus;
    @JsonDeserialize(using=StrictProjectStringDeserializer.class) private String title;
    @JsonDeserialize(using=StrictProjectDateDeserializer.class) private LocalDate dueDate;
    private MilestoneStatus status;
    @JsonSetter public void setTitle(String v){hasTitle=true;title=v;}
    @JsonSetter public void setDueDate(LocalDate v){hasDueDate=true;dueDate=v;}
    @JsonSetter public void setStatus(JsonNode v){
        hasStatus=true;
        if(v==null||!v.isString())throw new IllegalArgumentException("Invalid milestone status");
        status=MilestoneStatus.valueOf(v.asString());
    }
    @JsonAnySetter public void unknown(String name,Object value){throw new IllegalArgumentException("Unsupported milestone field");}
    public void validate(){
        if(!hasTitle&&!hasDueDate&&!hasStatus)throw new IllegalArgumentException("Empty milestone patch");
        if(hasTitle&&(title==null||title.isBlank()||title.length()>200)||hasDueDate&&dueDate==null||hasStatus&&status==null)
            throw new IllegalArgumentException("Invalid milestone patch");
    }
    public boolean hasTitle(){return hasTitle;} public boolean hasDueDate(){return hasDueDate;} public boolean hasStatus(){return hasStatus;}
    public String title(){return title;} public LocalDate dueDate(){return dueDate;} public MilestoneStatus status(){return status;}
}
