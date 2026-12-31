package org.openmrs.module.appointments.util;

import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentServiceType;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;
import java.sql.Time;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Collectors;
import org.openmrs.api.context.Context;

public final class AppointmentServiceCapacityUtil {
    public static final String GP_DEFAULT_MINUTES_PER_APPOINTMENT = "appointments.defaultMinutesPerAppointment";
    public static final String GP_DEFAULT_DURATION_MINUTES = "appointments.defaultSlotDurationMinutes";

    // fallback if GP missing/invalid
    public static final int DEFAULT_MINUTES_PER_APPOINTMENT = 5;
    public static final int DEFAULT_DURATION_MINUTES = 15;
    // public static final List<AppointmentStatus> OCCUPYING_STATUSES = Collections.unmodifiableList(Arrays.asList(
    //     AppointmentStatus.Scheduled,
    //     AppointmentStatus.CheckedIn,
    //     AppointmentStatus.Requested,
    //     AppointmentStatus.Arrived
    // ));
    public static final List<AppointmentStatus> SLOT_BLOCKING_STATUSES = Collections.unmodifiableList(
                                            EnumSet.allOf(AppointmentStatus.class).stream()
                                            .filter(status -> status != AppointmentStatus.Cancelled)
                                            .collect(Collectors.toList())
                                        );

    private AppointmentServiceCapacityUtil() {}

    public static int resolveSlotCapacity(
            AppointmentServiceDefinition service,
            ServiceWeeklyAvailability weeklyAvailability,
            int durationMins) {

        Integer configured = resolveMaxAppointmentsPerSlot(service, weeklyAvailability);
        if (configured != null) {
            return configured;
        }
        return Math.max(1, durationMins / getDefaultMinutesPerAppointment());
    }

    public static int resolveSlotCapacity(
            AppointmentServiceDefinition service,
            ServiceAdditionalAvailability additionalAvailability,
            int durationMins) {
        if (additionalAvailability != null && additionalAvailability.getMaxAppointmentsPerSlot() != null) {
            return additionalAvailability.getMaxAppointmentsPerSlot();
        }
        return resolveSlotCapacity(service, (ServiceWeeklyAvailability) null, durationMins);
    }

    /**
     * Capacity of the slot starting at {@code slotStart}: the weekly (or service-hours) capacity when one of
     * those slots starts at that time, plus the capacity of every date-specific extra window with a slot
     * starting at that time.
     * When no window covers the slot, falls back to the first weekly window of the day (previous behaviour).
     *
     * @param capacityDurationMins duration used for the default capacity (minutes / minutes-per-appointment)
     */
    public static int resolveCombinedSlotCapacity(AppointmentServiceDefinition service,
                                                  Date slotStart,
                                                  int capacityDurationMins,
                                                  List<ServiceAdditionalAvailability> additionalAvailabilities) {
        int slotDurationMins = resolveDurationMins(service, null);
        int capacity = 0;
        boolean covered = false;

        List<ServiceWeeklyAvailability> weekly = getWeeklyAvailabilitiesForDay(service, toDayOfWeek(slotStart));
        if (hasWeeklyAvailability(service)) {
            for (ServiceWeeklyAvailability window : weekly) {
                if (startsGeneratedSlot(slotStart, window.getStartTime(), window.getEndTime(), slotDurationMins)) {
                    capacity += resolveSlotCapacity(service, window, capacityDurationMins);
                    covered = true;
                    break;
                }
            }
        } else if (startsGeneratedSlot(slotStart, service.getStartTime(), service.getEndTime(), slotDurationMins)) {
            capacity += resolveSlotCapacity(service, (ServiceWeeklyAvailability) null, capacityDurationMins);
            covered = true;
        }

        if (additionalAvailabilities != null) {
            for (ServiceAdditionalAvailability window : additionalAvailabilities) {
                if (startsGeneratedSlot(slotStart, window.getStartTime(), window.getEndTime(), slotDurationMins)) {
                    capacity += resolveSlotCapacity(service, window, capacityDurationMins);
                    covered = true;
                }
            }
        }

        if (!covered) {
            return resolveSlotCapacity(service, weekly.isEmpty() ? null : weekly.get(0), capacityDurationMins);
        }
        return capacity;
    }

    // Matches how getAvailableSlots merges windows: only a slot that starts at the same time counts.
    private static boolean startsGeneratedSlot(Date start, Time windowStart, Time windowEnd, int durationMins) {
        for (Date[] slot : generateSlots(start, windowStart, windowEnd, durationMins)) {
            if (slot[0].getTime() / 1000 == start.getTime() / 1000) {
                return true;
            }
        }
        return false;
    }

    private static int getGlobalPropertyInt(String propertyName, int defaultValue) {
        try {
            String value = Context.getAdministrationService()
                    .getGlobalProperty(propertyName, String.valueOf(defaultValue));
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public static int getDefaultMinutesPerAppointment() {
        return getGlobalPropertyInt(GP_DEFAULT_MINUTES_PER_APPOINTMENT, DEFAULT_MINUTES_PER_APPOINTMENT);
    }

    public static int getDefaultDurationMinutes() {
        return getGlobalPropertyInt(GP_DEFAULT_DURATION_MINUTES, DEFAULT_DURATION_MINUTES);
    }

    public static Integer resolveMaxAppointmentsPerSlot(AppointmentServiceDefinition service, ServiceWeeklyAvailability weeklyAvailability) {
        if (weeklyAvailability != null && weeklyAvailability.getMaxAppointmentsPerSlot() != null) {
            return weeklyAvailability.getMaxAppointmentsPerSlot();
        }
        return service != null ? service.getMaxAppointmentsPerSlot() : null;
    }

    public static List<ServiceWeeklyAvailability> getWeeklyAvailabilitiesForDay(AppointmentServiceDefinition service, DayOfWeek dayOfWeek) {
        if (service == null || service.getWeeklyAvailability() == null) {
            return Collections.emptyList();
        }
        return service.getWeeklyAvailability().stream()
                .filter(avail -> !avail.getVoided())
                .filter(avail -> avail.getDayOfWeek() == dayOfWeek)
                .collect(Collectors.toList());
    }

    public static boolean hasWeeklyAvailability(AppointmentServiceDefinition service) {
        return service != null && service.getWeeklyAvailability() != null && service.getWeeklyAvailability().stream().anyMatch(avail -> !avail.getVoided());
    }

    public static int resolveDurationMins(AppointmentServiceDefinition service, AppointmentServiceType serviceType) {
        if (service != null && service.getDurationMins() != null) {
            return service.getDurationMins();
        }

        if (serviceType != null && serviceType.getDuration() != null) {
            return serviceType.getDuration();
        }
        return getDefaultDurationMinutes();
    }

    public static int resolveDurationMins(Appointment appointment) {
        return resolveDurationMins(appointment.getService(), appointment.getServiceType());
    }

    public static Date resolveAppointmentEndDateTime(Appointment appointment) {
        if (appointment.getEndDateTime() != null) {
            return appointment.getEndDateTime();
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(appointment.getStartDateTime());
        calendar.add(Calendar.MINUTE, resolveDurationMins(appointment));
        return calendar.getTime();
    }

    public static List<Date[]> generateSlots(Date date, Time startTime, Time endTime, int durationMins) {
        if (date == null || startTime == null || endTime == null || durationMins <= 0) {
            return Collections.emptyList();
        }

        List<Date[]> slots = new ArrayList<>();
        Calendar slotStart = combineDateAndTime(date, startTime);
        Calendar windowEnd = combineDateAndTime(date, endTime);

        while (true) {
            Calendar slotEnd = (Calendar) slotStart.clone();
            slotEnd.add(Calendar.MINUTE, durationMins);
            if (slotEnd.after(windowEnd)) {
                break;
            }

            slots.add(new Date[]{slotStart.getTime(), slotEnd.getTime()});
            slotStart = slotEnd;
        }
        return slots;
    }

    public static long millisOfDay(Date date) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(date);
        return ((calendar.get(Calendar.HOUR_OF_DAY) * 60L + calendar.get(Calendar.MINUTE)) * 60L
                + calendar.get(Calendar.SECOND)) * 1000L;
    }

    public static DayOfWeek toDayOfWeek(Date date) {
        LocalDate localDate = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return localDate.getDayOfWeek();
    }
    private static Calendar combineDateAndTime(Date date, Time time) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(date);
        Calendar timeCalendar = Calendar.getInstance();
        timeCalendar.setTime(time);
        calendar.set(Calendar.HOUR_OF_DAY, timeCalendar.get(Calendar.HOUR_OF_DAY));
        calendar.set(Calendar.MINUTE, timeCalendar.get(Calendar.MINUTE));
        calendar.set(Calendar.SECOND, timeCalendar.get(Calendar.SECOND));
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar;
    }
}
