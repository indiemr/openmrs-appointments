package org.openmrs.module.appointments.service.impl;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Patient;
import org.openmrs.Provider;
import org.openmrs.api.context.Context;
import org.openmrs.module.appointments.helper.ResourceSourceHelper;
import org.openmrs.module.appointments.dao.AppointmentDao;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.dao.AppointmentHoldDao;
import org.openmrs.module.appointments.exception.AppointmentErrorReason;
import org.openmrs.module.appointments.exception.AppointmentReasonException;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentHold;
import org.openmrs.module.appointments.model.AppointmentHoldStatus;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.service.AppointmentHoldService;
import org.openmrs.module.appointments.util.AppointmentBookingRulesUtil;
import org.openmrs.module.appointments.util.AppointmentServiceCapacityUtil;
import org.springframework.transaction.annotation.Transactional;

import java.util.Calendar;
import java.util.Date;
import java.util.Collections;
import java.util.List;

@Transactional
public class AppointmentHoldServiceImpl implements AppointmentHoldService {

    public static final String GP_HOLD_MINUTES = "appointments.holdMinutes";
    public static final int DEFAULT_HOLD_MINUTES = 7;
    public static final String GP_HOLD_EXTEND_MINUTES = "appointments.holdExtendMinutes";
    public static final int DEFAULT_HOLD_EXTEND_MINUTES = 7;
    public static final String GP_HOLD_MAX_MINUTES = "appointments.holdMaxMinutes";
    public static final int DEFAULT_HOLD_MAX_MINUTES = 30;
    public static final String GP_HOLD_MAX_ACTIVE_PER_PATIENT = "appointments.holdMaxActivePerPatient";
    public static final int DEFAULT_HOLD_MAX_ACTIVE_PER_PATIENT = 2;
    public static final String GP_HOLD_MAX_UNUSED_PER_PATIENT_PER_DAY = "appointments.holdMaxUnusedPerPatientPerDay";
    public static final int DEFAULT_HOLD_MAX_UNUSED_PER_PATIENT_PER_DAY = 5;
    private static final long ONE_DAY_MILLIS = 24L * 60 * 60 * 1000;
    private static final int LOCK_TIMEOUT_SECONDS = 5;

    private final Log log = LogFactory.getLog(getClass());
    private AppointmentHoldDao appointmentHoldDao;
    private AppointmentDao appointmentDao;
    private ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao;

    public void setServiceAdditionalAvailabilityDao(ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao) {
        this.serviceAdditionalAvailabilityDao = serviceAdditionalAvailabilityDao;
    }

    public void setAppointmentHoldDao(AppointmentHoldDao appointmentHoldDao) {
        this.appointmentHoldDao = appointmentHoldDao;
    }

    public void setAppointmentDao(AppointmentDao appointmentDao) {
        this.appointmentDao = appointmentDao;
    }

    @Override
    public AppointmentHold createHold(AppointmentHold hold) {
        validateForCreate(hold);
        if (hold.getEndDateTime() == null) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTime(hold.getStartDateTime());
            calendar.add(Calendar.MINUTE, AppointmentServiceCapacityUtil.resolveDurationMins(
                    hold.getService(), null));
            hold.setEndDateTime(calendar.getTime());
        }

        // Patient lock first, then slot lock: fixed order avoids deadlocks between concurrent holds
        String patientLockKey = patientLockKey(hold.getPatient());
        if (!appointmentHoldDao.acquireSlotLock(patientLockKey, LOCK_TIMEOUT_SECONDS)) {
            throw new AppointmentReasonException(AppointmentErrorReason.SLOT_LOCK_BUSY, "Could not lock slot. Please retry.");
        }
        try {
            validatePatientHoldLimits(hold.getPatient());
            AppointmentHold saved = holdSlot(hold);
            // Same transaction as the hold insert, so a failure here rolls the hold back too
            ResourceSourceHelper.recordHold(saved);
            return saved;
        } finally {
            appointmentHoldDao.releaseSlotLock(patientLockKey);
        }
    }

    private void validatePatientHoldLimits(Patient patient) {
        int maxActive = holdMaxActivePerPatient();
        if (appointmentHoldDao.countActiveForPatient(patient) >= maxActive) {
            throw new AppointmentReasonException(AppointmentErrorReason.ACTIVE_HOLD_LIMIT, "You already have " + maxActive
                    + " slot(s) on hold. Book or release a held slot before holding another.");
        }
        Date since = new Date(System.currentTimeMillis() - ONE_DAY_MILLIS);
        if (appointmentHoldDao.countUnusedForPatientSince(patient, since) >= holdMaxUnusedPerPatientPerDay()) {
            throw new AppointmentReasonException(AppointmentErrorReason.UNUSED_HOLD_LIMIT,
                    "Too many unused slot holds in the last 24 hours. Please try again later.");
        }
    }

    private AppointmentHold holdSlot(AppointmentHold hold) {
        String lockKey = slotLockKey(hold.getService(), hold.getStartDateTime());
        if (!appointmentHoldDao.acquireSlotLock(lockKey, LOCK_TIMEOUT_SECONDS)) {
            throw new AppointmentReasonException(AppointmentErrorReason.SLOT_LOCK_BUSY, "Could not lock slot. Please retry.");
        }
        try {
            int capacity = resolveCapacity(hold);
            Provider provider = hold.getService().getProvider();
            int bookedAppointments;
            if (provider != null) {
                bookedAppointments = appointmentDao.countOverlappingAppointmentsForProvider(
                        provider,
                        hold.getStartDateTime(),
                        hold.getEndDateTime(),
                        null,
                        AppointmentServiceCapacityUtil.SLOT_BLOCKING_STATUSES);
            } else {
                bookedAppointments = appointmentDao.countOverlappingAppointmentsForService(
                        hold.getService(),
                        provider,
                        hold.getStartDateTime(),
                        hold.getEndDateTime(),
                        null,
                        AppointmentServiceCapacityUtil.SLOT_BLOCKING_STATUSES);
            }
            int bookedHolds = appointmentHoldDao.countUnexpiredOverlapping(
                hold.getService(), hold.getStartDateTime(), hold.getEndDateTime(), null);
            if (bookedAppointments + bookedHolds >= capacity) {
                throw new AppointmentReasonException(AppointmentErrorReason.SLOT_FULL, AppointmentErrorReason.SLOT_FULL.getMessage());
            }

            hold.setStatus(AppointmentHoldStatus.HELD);
            hold.setExpiresAt(new Date(System.currentTimeMillis() + holdMinutes() * 60_000L));
            return appointmentHoldDao.save(hold);
        } finally {
            appointmentHoldDao.releaseSlotLock(lockKey);
        }
    }

    @Override
    public AppointmentHold consumeHold(String holdUuid, Appointment appointment) {
        boolean consumed = appointmentHoldDao.consumeIfActive(holdUuid, appointment);
        if (!consumed) {
            appointmentHoldDao.expireIfDue(holdUuid);
            throw new AppointmentReasonException(inactiveReason(appointmentHoldDao.getByUuid(holdUuid)),
                    "Appointment hold has expired or is no longer active.");
        }
        AppointmentHold hold = appointmentHoldDao.getByUuid(holdUuid);
        log.info("Consumed appointment hold " + holdUuid);
        return hold;
    }

    @Override
    public AppointmentHold releaseHold(String holdUuid) {
        if (StringUtils.isBlank(holdUuid)) {
            throw new AppointmentReasonException(AppointmentErrorReason.INVALID_REQUEST, "holdUuid is required");
        }
        // Update before load so the session doesn't hand back a stale HELD entity
        boolean released = appointmentHoldDao.releaseIfHeld(holdUuid, Context.getAuthenticatedUser(), new Date());
        AppointmentHold hold = appointmentHoldDao.getByUuid(holdUuid);
        if (hold == null) {
            return null;
        }
        if (!released && AppointmentHoldStatus.CONSUMED.equals(hold.getStatus())) {
            throw new AppointmentReasonException(AppointmentErrorReason.HOLD_ALREADY_USED,
                    "Appointment hold has already been used to book an appointment. Cancel the appointment instead.");
        }
        if (released) {
            log.info("Released appointment hold " + holdUuid);
        }
        return hold;
    }

    @Override
    public AppointmentHold extendHold(String holdUuid) {
        if (StringUtils.isBlank(holdUuid)) {
            throw new AppointmentReasonException(AppointmentErrorReason.INVALID_REQUEST, "holdUuid is required");
        }
        AppointmentHold hold = appointmentHoldDao.getByUuid(holdUuid);
        if (hold == null) {
            return null;
        }
        Date now = new Date();
        if (!AppointmentHoldStatus.HELD.equals(hold.getStatus()) || !hold.getExpiresAt().after(now)) {
            throw new AppointmentReasonException(inactiveReason(hold),
                    "Appointment hold has expired or is no longer active. Please hold the slot again.");
        }

        // New expiry is now + extend window, never beyond dateCreated + max hold time
        Date maxExpiresAt = new Date(hold.getDateCreated().getTime() + holdMaxMinutes() * 60_000L);
        if (!hold.getExpiresAt().before(maxExpiresAt)) {
            throw new AppointmentReasonException(AppointmentErrorReason.HOLD_MAX_TIME_REACHED,
                    "Maximum hold time of " + holdMaxMinutes() + " minutes reached for this slot.");
        }
        Date requested = new Date(now.getTime() + holdExtendMinutes() * 60_000L);
        Date newExpiresAt = requested.before(maxExpiresAt) ? requested : maxExpiresAt;
        if (!newExpiresAt.after(hold.getExpiresAt())) {
            // Already extended past this point (e.g. repeated call); nothing to do
            return hold;
        }

        if (!appointmentHoldDao.extendIfActive(hold, newExpiresAt, Context.getAuthenticatedUser(), now)) {
            throw new AppointmentReasonException(inactiveReason(appointmentHoldDao.getByUuid(holdUuid)),
                    "Appointment hold has expired or is no longer active. Please hold the slot again.");
        }
        log.info("Extended appointment hold " + holdUuid + " until " + newExpiresAt);
        return hold;
    }

    @Override
    public boolean expireHold(String holdUuid) {
        return appointmentHoldDao.expireIfDue(holdUuid);
    }

    @Override
    public int expireDueHolds() {
        int expired = appointmentHoldDao.expireAllDue();
        log.info("Expired " + expired + " appointment hold(s)");
        return expired;
    }

    @Override
    public AppointmentHold getByUuid(String uuid) {
        AppointmentHold hold = appointmentHoldDao.getByUuid(uuid);
        if (hold != null && AppointmentHoldStatus.HELD.equals(hold.getStatus())
                && hold.getExpiresAt() != null && !hold.getExpiresAt().after(new Date())) {
            if (appointmentHoldDao.expireIfDue(uuid)) {
                // Bulk update bypasses the session; reload so the caller sees EXPIRED
                appointmentHoldDao.refresh(hold);
            }
        }
        return hold;
    }

    private void validateForCreate(AppointmentHold hold) {
        if (hold == null || hold.getService() == null || hold.getPatient() == null
                || hold.getStartDateTime() == null) {
            throw new AppointmentReasonException(AppointmentErrorReason.INVALID_REQUEST,
                    "service, patient and startDateTime are required");
        }
        if (!AppointmentBookingRulesUtil.isDateWithinBookingWindow(hold.getService(), hold.getStartDateTime())) {
            throw new AppointmentReasonException(AppointmentErrorReason.OUTSIDE_BOOKING_WINDOW,
                    AppointmentErrorReason.OUTSIDE_BOOKING_WINDOW.getMessage());
        }
    }

    // A hold that is not HELD (or is HELD past expiresAt) counts as expired unless released or used
    private AppointmentErrorReason inactiveReason(AppointmentHold hold) {
        if (hold != null && AppointmentHoldStatus.RELEASED.equals(hold.getStatus())) {
            return AppointmentErrorReason.HOLD_RELEASED;
        }
        if (hold != null && AppointmentHoldStatus.CONSUMED.equals(hold.getStatus())) {
            return AppointmentErrorReason.HOLD_ALREADY_USED;
        }
        return AppointmentErrorReason.HOLD_EXPIRED;
    }

    private int holdMinutes() {
        return positiveIntProperty(GP_HOLD_MINUTES, DEFAULT_HOLD_MINUTES);
    }

    private int holdExtendMinutes() {
        return positiveIntProperty(GP_HOLD_EXTEND_MINUTES, DEFAULT_HOLD_EXTEND_MINUTES);
    }

    private int holdMaxMinutes() {
        return positiveIntProperty(GP_HOLD_MAX_MINUTES, DEFAULT_HOLD_MAX_MINUTES);
    }

    private int holdMaxActivePerPatient() {
        return positiveIntProperty(GP_HOLD_MAX_ACTIVE_PER_PATIENT, DEFAULT_HOLD_MAX_ACTIVE_PER_PATIENT);
    }

    private int holdMaxUnusedPerPatientPerDay() {
        return positiveIntProperty(GP_HOLD_MAX_UNUSED_PER_PATIENT_PER_DAY, DEFAULT_HOLD_MAX_UNUSED_PER_PATIENT_PER_DAY);
    }

    private int positiveIntProperty(String property, int defaultValue) {
        String value = Context.getAdministrationService()
                .getGlobalProperty(property, String.valueOf(defaultValue));
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private int resolveCapacity(AppointmentHold hold) {
        AppointmentServiceDefinition service = hold.getService();
        int durationMins = AppointmentServiceCapacityUtil.resolveDurationMins(service, null);
        List<ServiceAdditionalAvailability> additional = serviceAdditionalAvailabilityDao == null
                ? Collections.<ServiceAdditionalAvailability>emptyList()
                : serviceAdditionalAvailabilityDao.findForServiceOnDate(service, hold.getStartDateTime());
        return AppointmentServiceCapacityUtil.resolveCombinedSlotCapacity(service, hold.getStartDateTime(),
                durationMins, additional);
    }

    private String slotLockKey(AppointmentServiceDefinition service, Date start) {
        return "ah-" + service.getAppointmentServiceId() + "-" + start.getTime();
    }

    private String patientLockKey(Patient patient) {
        return "ahp-" + patient.getPatientId();
    }
}