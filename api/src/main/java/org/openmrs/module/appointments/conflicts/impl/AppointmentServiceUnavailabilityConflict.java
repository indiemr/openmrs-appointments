package org.openmrs.module.appointments.conflicts.impl;

import org.openmrs.module.appointments.conflicts.AppointmentConflict;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.AppointmentConflictType;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;
import org.openmrs.module.appointments.util.AppointmentServiceCapacityUtil;
import org.openmrs.module.appointments.util.DateUtil;

import java.sql.Time;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.openmrs.module.appointments.model.AppointmentConflictType.SERVICE_UNAVAILABLE;
import static org.openmrs.module.appointments.util.DateUtil.getEpochTime;

public class AppointmentServiceUnavailabilityConflict implements AppointmentConflict {

    private final static String DAY_OF_WEEK_PATTERN = "EEEE";
    private final SimpleDateFormat DayFormat = new SimpleDateFormat(DAY_OF_WEEK_PATTERN);

    private ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao;

    public void setServiceAdditionalAvailabilityDao(ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao) {
        this.serviceAdditionalAvailabilityDao = serviceAdditionalAvailabilityDao;
    }

    @Override
    public AppointmentConflictType getType() {
        return SERVICE_UNAVAILABLE;
    }

    @Override
    public List<Appointment> getConflicts(List<Appointment> appointments) {
        List<Appointment> conflictingAppointments = new ArrayList<>();
        for (Appointment appointment : appointments) {
            AppointmentServiceDefinition appointmentServiceDefinition = appointment.getService();
            boolean isConflicting = checkConflicts(appointment, appointmentServiceDefinition)
                    && !isCoveredByAdditionalAvailability(appointment, appointmentServiceDefinition);
            if (isConflicting)
                conflictingAppointments.add(appointment);
        }
        return conflictingAppointments;
    }

    private boolean checkConflicts(Appointment appointment, AppointmentServiceDefinition appointmentServiceDefinition) {
        if (appointment.isDateOnlyAppointment()) {
            if (appointment.getAppointmentDate() == null) {
                return false;
            }
            Set<ServiceWeeklyAvailability> weeklyAvailableDays = appointmentServiceDefinition.getWeeklyAvailability();
            if (!isObjectPresent(weeklyAvailableDays)) {
                return false;
            }
            String appointmentDay = DayFormat.format(appointment.getAppointmentDate());
            boolean dayAvailable = weeklyAvailableDays.stream()
                    .anyMatch(day -> day.isSameDay(appointmentDay));
            return !dayAvailable;  // conflict only if service not available that day
        }

        Set<ServiceWeeklyAvailability> weeklyAvailableDays = appointmentServiceDefinition.getWeeklyAvailability();
        if (isObjectPresent(weeklyAvailableDays)) {
            String appointmentDay = DayFormat.format(appointment.getStartDateTime());
            List<ServiceWeeklyAvailability> dayAvailabilities = weeklyAvailableDays.stream()
                    .filter(day -> day.isSameDay(appointmentDay)).collect(Collectors.toList());
            if (!dayAvailabilities.isEmpty())
                return dayAvailabilities.stream().allMatch(availableDay ->
                        checkTimeAvailability(appointment, availableDay.getStartTime().getTime(), availableDay.getEndTime().getTime()));
            return true;
        }
        Time serviceStartTime = appointmentServiceDefinition.getStartTime();
        Time serviceEndTime = appointmentServiceDefinition.getEndTime();
        long serviceStartMillis = serviceStartTime != null ? serviceStartTime.getTime() : DateUtil.getStartOfDay().getTime();
        long serviceEndMillis = serviceEndTime != null ? serviceEndTime.getTime() : DateUtil.getEndOfDay().getTime();
        return checkTimeAvailability(appointment, serviceStartMillis, serviceEndMillis);
    }

    /**
     * True when the appointment falls inside a date-specific extra availability window of the service.
     * For date-only appointments, any extra window on that date counts.
     */
    private boolean isCoveredByAdditionalAvailability(Appointment appointment, AppointmentServiceDefinition service) {
        Date appointmentDate = appointment.isDateOnlyAppointment()
                ? appointment.getAppointmentDate() : appointment.getStartDateTime();
        List<ServiceAdditionalAvailability> additional = loadAdditionalAvailabilities(service, appointmentDate);
        if (additional.isEmpty()) {
            return false;
        }
        if (appointment.isDateOnlyAppointment()) {
            return true;
        }
        if (appointment.getEndDateTime() == null
                || !appointment.getStartDateTime().before(appointment.getEndDateTime())) {
            return false;
        }
        long start = AppointmentServiceCapacityUtil.millisOfDay(appointment.getStartDateTime());
        long end = AppointmentServiceCapacityUtil.millisOfDay(appointment.getEndDateTime());
        return additional.stream().anyMatch(window ->
                start >= AppointmentServiceCapacityUtil.millisOfDay(window.getStartTime())
                        && end <= AppointmentServiceCapacityUtil.millisOfDay(window.getEndTime())
                        && start < end);
    }

    private List<ServiceAdditionalAvailability> loadAdditionalAvailabilities(AppointmentServiceDefinition service,
                                                                             Date date) {
        if (serviceAdditionalAvailabilityDao == null || service == null || date == null) {
            return Collections.emptyList();
        }
        return serviceAdditionalAvailabilityDao.findForServiceOnDate(service, date);
    }

    private boolean isObjectPresent(Collection<?> object) {
        return Objects.nonNull(object) && !object.isEmpty();
    }

    private boolean checkTimeAvailability(Appointment appointment, long serviceStartTime, long serviceEndTime) {
        long appointmentStartTimeMilliSeconds = getEpochTime(appointment.getStartDateTime().getTime());
        long appointmentEndTimeMilliSeconds = getEpochTime(appointment.getEndDateTime().getTime());
        long serviceStartTimeMilliSeconds = getEpochTime(serviceStartTime);
        long serviceEndTimeMilliSeconds = getEpochTime(serviceEndTime);
        boolean isConflict = (appointmentStartTimeMilliSeconds >= appointmentEndTimeMilliSeconds)
                || ((appointmentStartTimeMilliSeconds < serviceStartTimeMilliSeconds)
                || (appointmentEndTimeMilliSeconds > serviceEndTimeMilliSeconds));
        return isConflict;
    }
}
