package com.relay.workflow;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A workflow with a draft -> publish lifecycle.
 *
 * <p>{@code draftDefinition} is the editable working copy. Publishing validates it and copies it into
 * {@code publishedDefinition}, which is frozen: edits never touch it, only a new publish replaces it.
 * Every run additionally snapshots the published definition, so even a re-publish cannot change
 * what an in-flight or historical run executes.
 */
@Entity
@Table(name = "workflows")
public class WorkflowEntity {

    @Id
    @Column(length = 100)
    private String id;

    @Column(nullable = false)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, length = 20)
    private String status; // draft | published

    @Column(name = "draft_definition", nullable = false, length = 1_000_000)
    private String draftDefinition;

    @Column(name = "published_definition", length = 1_000_000)
    private String publishedDefinition;

    @Column(name = "published_version", nullable = false)
    private int publishedVersion;

    @Column(name = "has_unpublished_changes", nullable = false)
    private boolean hasUnpublishedChanges;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDraftDefinition() { return draftDefinition; }
    public void setDraftDefinition(String draftDefinition) { this.draftDefinition = draftDefinition; }
    public String getPublishedDefinition() { return publishedDefinition; }
    public void setPublishedDefinition(String publishedDefinition) { this.publishedDefinition = publishedDefinition; }
    public int getPublishedVersion() { return publishedVersion; }
    public void setPublishedVersion(int publishedVersion) { this.publishedVersion = publishedVersion; }
    public boolean isHasUnpublishedChanges() { return hasUnpublishedChanges; }
    public void setHasUnpublishedChanges(boolean hasUnpublishedChanges) { this.hasUnpublishedChanges = hasUnpublishedChanges; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }

    public boolean isPublished() { return publishedDefinition != null; }
}
