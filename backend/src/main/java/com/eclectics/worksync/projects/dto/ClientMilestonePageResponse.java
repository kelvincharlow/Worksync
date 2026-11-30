package com.eclectics.worksync.projects.dto;
import java.util.List;
/** Viewer listing never loads unpublished internal milestones or their counts. */
public record ClientMilestonePageResponse(List<ClientMilestoneResponse> content,int page,int size,long totalElements){
    public static ClientMilestonePageResponse unpublished(int page,int size){return new ClientMilestonePageResponse(List.of(),page,size,0);}
}
