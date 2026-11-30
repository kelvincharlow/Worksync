package com.eclectics.worksync.projects.dto;
import java.util.List;
import org.springframework.data.domain.Page;
public record MilestonePageResponse(List<MilestoneResponse> content,int page,int size,long totalElements){
    public static MilestonePageResponse from(Page<MilestoneResponse> p){return new MilestonePageResponse(p.getContent(),p.getNumber(),p.getSize(),p.getTotalElements());}
}
