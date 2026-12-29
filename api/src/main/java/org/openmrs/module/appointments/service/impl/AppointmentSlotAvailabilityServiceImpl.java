package org.openmrs.module.appointments.service.impl;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Provider;
import org.openmrs.module.appointments.dao.AppointmentDao;
import org.openmrs.module.appointments.dao.AppointmentHoldDao;
import org.openmrs.module.appointments.dao.AppointmentServiceDao;
import org.openmrs.module.appointments.dao.AppointmentUnavailabilityDao;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentSlotAvailability;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.openmrs.module.appointments.model.AppointmentUnavailability;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;
import org.openmrs.module.appointments.service.AppointmentSlotAvailabilityService;
import org.openmrs.module.appointments.util.AppointmentBookingRulesUtil;
import org.openmrs.module.appointments.util.AppointmentServiceCapacityUtil;
import org.openmrs.module.appointments.util.AppointmentUnavailabilityUtil;

import java.sql.Time;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class AppointmentSlotAvailabilityServiceImpl implements AppointmentSlotAvailabilityService {
    private AppointmentServiceDao appointmentServiceDao;
    private AppointmentDao appointmentDao;
    private AppointmentHoldDao appointmentHoldDao;
    private AppointmentUnavailabilityDao appointmentUnavailabilityDao;
    private ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao;

    public void setServiceAdditionalAvailabilityDao(ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao) {
        this.serviceAdditionalAvailabilityDao = serviceAdditionalAvailabilityDao;
    }

    public void setAppointmentServiceDao(AppointmentServiceDao appointmentServiceDao) {
        this.appointmentServiceDao = appointmentServiceDao;
    }

    public void setAppointmentHoldDao(AppointmentHoldDao appointmentHoldDao) {
        this.appointmentHoldDao = appointmentHoldDao;
    }

    public void setAppointmentDao(AppointmentDao appointmentDao) {
        this.appointmentDao = appointmentDao;
    }

    public void setAppointmentUnavailabilityDao(AppointmentUnavailabilityDao appointmentUnavailabilityDao) {
        this.appointmentUnavailabilityDao = appointmentUnavailabilityDao;
    }

    @Override
    public List<AppointmentSlotAvailability> getAvailableSlots(String serviceUuid, Date date,
            String excludeAppointmentUuid, String patientUuid) {
        AppointmentServiceDefinition service = appointmentServiceDao.getAppointmentServiceByUuid(serviceUuid);
        if (service == null) {
            throw new IllegalArgumentException("Appointment Service does not exist");
        }
        if (date == null) {
            throw new IllegalArgumentException("date is required");
        }

        if (!AppointmentBookingRulesUtil.isDateWithinBookingWindow(service, date)) {
            return Collections.emptyList();
        }

        Provider provider = service.getProvider();
        int durationMins = AppointmentServiceCapacityUtil.resolveDurationMins(service, null);
        DayOfWeek dayOfWeek = AppointmentServiceCapacityUtil.toDayOfWeek(date);
        List<AppointmentUnavailability> unavailabilities = loadUnavailabilitiesForDate(service, provider, date);
        List<Appointment> patientAppointments = loadPatientAppointmentsForDate(patientUuid, date, excludeAppointmentUuid);

        List<AppointmentSlotAvailability> result = new ArrayList<>();
        List<ServiceWeeklyAvailability> weeklyAvailabilities = AppointmentServiceCapacityUtil
                .getWeeklyAvailabilitiesForDay(service, dayOfWeek);
        if (AppointmentServiceCapacityUtil.hasWeeklyAvailability(service)) {
            for (ServiceWeeklyAvailability weeklyAvailability : weeklyAvailabilities) {
                result.addAll(buildSlotsForWindow(service, date, weeklyAvailability.getStartTime(),
                        weeklyAvailability.getEndTime(), durationMins, weeklyAvailability, unavailabilities));
            }
        } else {
            result.addAll(buildSlotsForWindow(service, date, service.getStartTime(), service.getEndTime(),
                    durationMins, null, unavailabilities));
        }

        // Date-specific extra windows are added on top of the weekly / service hours. Where an extra slot
        // falls on an existing slot, its capacity is added to that slot instead of creating a duplicate.
        Map<Long, AppointmentSlotAvailability> slotsByStart = new HashMap<>();
        for (AppointmentSlotAvailability slot : result) {
            slotsByStart.putIfAbsent(slot.getStartDateTime().getTime(), slot);
        }
        for (ServiceAdditionalAvailability additional : loadAdditionalAvailabilitiesForDate(service, date)) {
            int capacity = AppointmentServiceCapacityUtil.resolveSlotCapacity(service, additional, durationMins);
            for (AppointmentSlotAvailability slot : buildSlotsForWindow(service, date, additional.getStartTime(),
                    additional.getEndTime(), durationMins, capacity, unavailabilities)) {
                AppointmentSlotAvailability existing = slotsByStart.get(slot.getStartDateTime().getTime());
                if (existing == null) {
                    slotsByStart.put(slot.getStartDateTime().getTime(), slot);
                    result.add(slot);
                } else {
                    existing.setCapacity(existing.getCapacity() + capacity);
                }
            }
        }
        result.sort(Comparator.comparing(AppointmentSlotAvailability::getStartDateTime));

        fillBookedAndAvailable(result, service, provider, excludeAppointmentUuid, patientAppointments);
        return result;
    }

    private List<ServiceAdditionalAvailability> loadAdditionalAvailabilitiesForDate(AppointmentServiceDefinition service,
                                                                                   Date date) {
        if (serviceAdditionalAvailabilityDao == null || service == null || date == null) {
            return Collections.emptyList();
        }
        return serviceAdditionalAvailabilityDao.findForServiceOnDate(service, date);
    }

    @Override
    public boolean isSlotCapacityExceeded(Appointment appointment) {
        if (appointment == null
                || appointment.getService() == null
                || appointment.getStartDateTime() == null
                || AppointmentStatus.Cancelled.equals(appointment.getStatus())) {
            return false;
        }
        AppointmentServiceDefinition service = appointment.getService();
        int durationMins = AppointmentServiceCapacityUtil.resolveDurationMins(appointment);
        int capacity = AppointmentServiceCapacityUtil.resolveCombinedSlotCapacity(service,
                appointment.getStartDateTime(), durationMins,
                loadAdditionalAvailabilitiesForDate(service, appointment.getStartDateTime()));
        Date slotStart = appointment.getStartDateTime();
        Date slotEnd = AppointmentServiceCapacityUtil.resolveAppointmentEndDateTime(appointment);
        Provider provider = service.getProvider();

        String excludeAppointmentUuid = resolveExcludeAppointmentUuid(appointment, slotStart, slotEnd);
        int booked = countBookedAppointments(service, provider, slotStart, slotEnd,
                excludeAppointmentUuid, appointment.getConvertingHoldUuid());
        return booked >= capacity;
    }

    private String resolveExcludeAppointmentUuid(Appointment appointment, Date slotStart, Date slotEnd) {
        if (appointment.getUuid() == null) {
            return null;
        }
        Appointment saved = appointmentDao.getAppointmentByUuid(appointment.getUuid());
        if (saved == null || saved.getStartDateTime() == null || saved.getEndDateTime() == null) {
            return null;
        }
        boolean alreadyInTargetSlot = saved.getStartDateTime().before(slotEnd)
                && saved.getEndDateTime().after(slotStart);
        return alreadyInTargetSlot ? appointment.getUuid() : null;
    }

    @Override
    public boolean isSlotBlocked(Appointment appointment) {
        if (appointment == null
                || appointment.getService() == null
                || appointment.getStartDateTime() == null
                || AppointmentStatus.Cancelled.equals(appointment.getStatus())) {
            return false;
        }
        AppointmentServiceDefinition service = appointment.getService();
        Date slotStart = appointment.getStartDateTime();
        Date slotEnd = AppointmentServiceCapacityUtil.resolveAppointmentEndDateTime(appointment);
        List<AppointmentUnavailability> unavailabilities = loadUnavailabilitiesForDate(
                service, service.getProvider(), appointment.getStartDateTime());
        return AppointmentUnavailabilityUtil.isSlotBlocked(unavailabilities, service, slotStart, slotEnd);
    }

    private List<AppointmentUnavailability> loadUnavailabilitiesForDate(AppointmentServiceDefinition service,
                                                                       Provider provider,
                                                                       Date date) {
        if (service == null || service.getLocation() == null || date == null) {
            return Collections.emptyList();
        }
        Date dayStart = AppointmentUnavailabilityUtil.startOfDay(date);
        Date dayEnd = AppointmentUnavailabilityUtil.endOfDay(date);
        return appointmentUnavailabilityDao.findOverlappingForServiceOnDate(
                service.getLocation(), service, provider, dayStart, dayEnd);
    }

    private List<Appointment> loadPatientAppointmentsForDate(
        String patientUuid,
        Date date,
        String excludeAppointmentUuid
    ) {
        if (StringUtils.isBlank(patientUuid) || date == null) {
            return Collections.emptyList();
        }

        Date dayStart = AppointmentUnavailabilityUtil.startOfDay(date);
        Date dayEnd = AppointmentUnavailabilityUtil.endOfDay(date);
        return appointmentDao.getOverlappingAppointmentsForPatient(
            patientUuid, 
            dayStart, 
            dayEnd, 
            excludeAppointmentUuid, 
            AppointmentServiceCapacityUtil.SLOT_BLOCKING_STATUSES
        );
    }

    private List<AppointmentSlotAvailability> buildSlotsForWindow(AppointmentServiceDefinition service,
            Date date,
            Time startTime,
            Time endTime,
            int durationMins,
            ServiceWeeklyAvailability weeklyAvailability,
            List<AppointmentUnavailability> unavailabilities
        ) {
        int capacity = AppointmentServiceCapacityUtil.resolveSlotCapacity(service, weeklyAvailability, durationMins);
        return buildSlotsForWindow(service, date, startTime, endTime, durationMins, capacity, unavailabilities);
    }

    private List<AppointmentSlotAvailability> buildSlotsForWindow(AppointmentServiceDefinition service,
            Date date,
            Time startTime,
            Time endTime,
            int durationMins,
            int capacity,
            List<AppointmentUnavailability> unavailabilities
        ) {
        List<AppointmentSlotAvailability> slots = new ArrayList<>();

        List<Date[]> timeSlots = AppointmentServiceCapacityUtil.generateSlots(date, startTime, endTime, durationMins);

        for (Date[] window : timeSlots) {
            AppointmentSlotAvailability slot = new AppointmentSlotAvailability();
            Date s = window[0];
            Date e = window[1];
            if (!AppointmentBookingRulesUtil.isSlotOutsideLeadTime(service, s)) {
                continue;
            }
            slot.setStartDateTime(s);
            slot.setEndDateTime(e);
            slot.setCapacity(capacity);
            slot.setBlocked(AppointmentUnavailabilityUtil.isSlotBlocked(unavailabilities, service, s, e));
            slot.setBooked(0);
            slot.setAvailable(0);
            slots.add(slot);
        }

        return slots;
    }

    /**
     * Reads the day's appointments and holds once, then counts them per slot in memory. One query per slot is too
     * slow for services with short slots. Blocked slots keep 0 booked and 0 available.
     */
    private void fillBookedAndAvailable(List<AppointmentSlotAvailability> slots,
            AppointmentServiceDefinition service,
            Provider provider,
            String excludeAppointmentUuid,
            List<Appointment> patientAppointments) {
        List<AppointmentSlotAvailability> openSlots = slots.stream()
                .filter(slot -> !slot.getBlocked())
                .collect(Collectors.toList());
        if (openSlots.isEmpty()) {
            return;
        }

        // openSlots is not empty, so min and max exist
        Date rangeStart = openSlots.stream().map(AppointmentSlotAvailability::getStartDateTime)
                .min(Date::compareTo).get();
        Date rangeEnd = openSlots.stream().map(AppointmentSlotAvailability::getEndDateTime)
                .max(Date::compareTo).get();
        List<Date[]> bookedTimes = loadBookedTimes(service, provider, rangeStart, rangeEnd, excludeAppointmentUuid);

        for (AppointmentSlotAvailability slot : openSlots) {
            int booked = countOverlapping(bookedTimes, slot.getStartDateTime(), slot.getEndDateTime());
            int available = Math.max(slot.getCapacity() - booked, 0);

            if (available > 0 && isPatientBusy(patientAppointments, slot.getStartDateTime(), slot.getEndDateTime())) {
                available = 0;
            }
            slot.setBooked(booked);
            slot.setAvailable(available);
        }
    }

    // Same rules as countBookedAppointments, for a range of slots instead of one slot
    private List<Date[]> loadBookedTimes(AppointmentServiceDefinition service, Provider provider,
            Date rangeStart, Date rangeEnd, String excludeAppointmentUuid) {
        List<AppointmentStatus> statuses = AppointmentServiceCapacityUtil.SLOT_BLOCKING_STATUSES;
        List<Date[]> bookedTimes = new ArrayList<>();
        if (provider != null) {
            bookedTimes.addAll(appointmentDao.getOverlappingAppointmentTimesForProvider(provider,
                    rangeStart, rangeEnd, excludeAppointmentUuid, statuses));
        } else {
            bookedTimes.addAll(appointmentDao.getOverlappingAppointmentTimesForService(service,
                    rangeStart, rangeEnd, excludeAppointmentUuid, statuses));
        }
        bookedTimes.addAll(appointmentHoldDao.getUnexpiredOverlappingTimes(service, rangeStart, rangeEnd));
        return bookedTimes;
    }

    private int countOverlapping(List<Date[]> bookedTimes, Date slotStart, Date slotEnd) {
        int count = 0;
        for (Date[] booked : bookedTimes) {
            if (booked[0].getTime() < slotEnd.getTime() && booked[1].getTime() > slotStart.getTime()) {
                count++;
            }
        }
        return count;
    }

    private boolean isPatientBusy(List<Appointment> patientAppointments, Date slotStart, Date slotEnd) {
        if (patientAppointments == null || patientAppointments.isEmpty()) {
            return false;
        }
        for (Appointment appointment: patientAppointments) {
            if (appointment.getStartDateTime() != null && appointment.getEndDateTime() != null
                && appointment.getStartDateTime().before(slotEnd) 
                && appointment.getEndDateTime().after(slotStart)) {
                    return true;
            }
        }
        return false;
    }

    private int countBookedAppointments(AppointmentServiceDefinition service, Provider provider, Date slotStart, Date slotEnd, String excludeAppointmentUuid, String excludeHoldUuid) {
        List<AppointmentStatus> statuses = AppointmentServiceCapacityUtil.SLOT_BLOCKING_STATUSES;
        int booked;
        if (provider != null) {
            booked = appointmentDao.countOverlappingAppointmentsForProvider(provider, slotStart, slotEnd, excludeAppointmentUuid, statuses);
        } else {
            booked = appointmentDao.countOverlappingAppointmentsForService(service, provider, slotStart, slotEnd, excludeAppointmentUuid, statuses);
        }
        booked += appointmentHoldDao.countUnexpiredOverlapping(service, slotStart, slotEnd, excludeHoldUuid);
        return booked;
    }
}
