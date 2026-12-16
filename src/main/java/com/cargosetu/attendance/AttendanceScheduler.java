package com.cargosetu.attendance;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 30 minutes: closes punch-ins left open long after the shift ended. */
@Component
@Slf4j
public class AttendanceScheduler {

    private final AttendanceService attendance;

    public AttendanceScheduler(AttendanceService attendance) {
        this.attendance = attendance;
    }

    @Scheduled(cron = "${attendance.close-cron:0 5/30 * * * *}", zone = "Asia/Kolkata")
    public void closeForgottenPunchOuts() {
        try {
            int closed = attendance.closeForgotten(AttendanceRules.now());
            if (closed > 0) log.info("Closed {} forgotten punch-outs", closed);
        } catch (Exception e) {
            log.error("Closing forgotten punch-outs failed", e);
        }
    }
}
