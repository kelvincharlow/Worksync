package com.eclectics.worksync.workitems.dto;

/** Main Task completion only; children of Tasks are counted through their parent. */
public record TaskProgressResponse(long totalTasks, long doneTasks) {}
