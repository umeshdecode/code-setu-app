package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** One row per company: selfie on punch, work-site flagging and when forgotten punch-outs close. */
@Entity
@Table(name = "tblm_attendance_setting")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceSetting {
    @Id
    @Column(name = "company_id")
    private Integer companyId;
    @Column(name = "selfie_required")
    private Boolean selfieRequired = false;
    /** Flag punches made away from every work site (never blocks). */
    @Column(name = "geofence_on")
    private Boolean geofenceOn = true;
    /** Minutes after shift end before an open punch-in is closed by the system. */
    @Column(name = "auto_close_after_minutes")
    private Integer autoCloseAfterMinutes = 240;
    @Column(name = "updated_by")
    private Long updatedBy;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
