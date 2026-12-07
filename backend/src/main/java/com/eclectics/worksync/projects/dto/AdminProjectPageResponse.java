package com.eclectics.worksync.projects.dto;
import java.util.List;
public record AdminProjectPageResponse(List<AdminProjectResponse> content,int page,int size,long totalElements) {}
