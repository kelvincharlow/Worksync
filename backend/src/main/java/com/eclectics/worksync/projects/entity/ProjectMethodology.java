package com.eclectics.worksync.projects.entity;

/** AGILE_PLANNING is reserved vocabulary, not an available feature. */
public enum ProjectMethodology {
    SIMPLE_TASKING, AGILE_PLANNING;

    public boolean isSupported() { return this == SIMPLE_TASKING; }
}
