package com.tradex.flashtrade.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(name = "log_retention_schedule")
public class LogRetentionSchedule {

    @Id
    private Long id;

    @Column(name = "archive_retention_days", nullable = false)
    private Integer archiveRetentionDays;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "stop_time", nullable = false)
    private LocalTime stopTime;

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Integer getArchiveRetentionDays() { return archiveRetentionDays; }
    public void setArchiveRetentionDays(Integer archiveRetentionDays) {
        this.archiveRetentionDays = archiveRetentionDays;
    }
    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }
    public LocalTime getStopTime() { return stopTime; }
    public void setStopTime(LocalTime stopTime) { this.stopTime = stopTime; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
