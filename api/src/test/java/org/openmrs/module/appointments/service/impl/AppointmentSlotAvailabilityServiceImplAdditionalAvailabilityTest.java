package org.openmrs.module.appointments.service.impl;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.runners.MockitoJUnitRunner;
import org.openmrs.module.appointments.dao.AppointmentDao;
import org.openmrs.module.appointments.dao.AppointmentHoldDao;
import org.openmrs.module.appointments.dao.AppointmentServiceDao;
import org.openmrs.module.appointments.dao.AppointmentUnavailabilityDao;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentSlotAvailability;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;

import java.sql.Time;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class AppointmentSlotAvailabilityServiceImplAdditionalAvailabilityTest {

    // Both are Saturdays in the future, so booking window / lead time rules don't interfere.
    private static final LocalDate EXTRA_DAY = LocalDate.of(2027, 12, 25);
    private static final LocalDate NORMAL_SATURDAY = LocalDate.of(2028, 1, 1);

    @Mock
    private AppointmentServiceDao appointmentServiceDao;
    @Mock
    private AppointmentDao appointmentDao;
    @Mock
    private AppointmentHoldDao appointmentHoldDao;
    @Mock
    private AppointmentUnavailabilityDao appointmentUnavailabilityDao;
    @Mock
    private ServiceAdditionalAvailabilityDao serviceAdditionalAvailabilityDao;

    @InjectMocks
    private AppointmentSlotAvailabilityServiceImpl slotAvailabilityService;

    private AppointmentServiceDefinition service;

    @Before
    public void setUp() {
        service = new AppointmentServiceDefinition();
        service.setUuid("service-uuid");
        service.setDurationMins(60);
        service.setMaxAppointmentsPerSlot(2);

        ServiceWeeklyAvailability saturdayMorning = new ServiceWeeklyAvailability();
        saturdayMorning.setDayOfWeek(DayOfWeek.SATURDAY);
        saturdayMorning.setStartTime(Time.valueOf("09:00:00"));
        saturdayMorning.setEndTime(Time.valueOf("11:00:00"));
        saturdayMorning.setVoided(false);
        service.setWeeklyAvailability(new HashSet<>(Collections.singletonList(saturdayMorning)));

        when(appointmentServiceDao.getAppointmentServiceByUuid("service-uuid")).thenReturn(service);
    }

    @Test
    public void shouldAddExtraSlotsOnTopOfWeeklySlotsForThatDateOnly() {
        ServiceAdditionalAvailability evening = additional(EXTRA_DAY, "17:00:00", "19:00:00", 5);
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenAnswer(invocation -> sameDay(invocation.getArgument(1), EXTRA_DAY)
                        ? Collections.singletonList(evening) : Collections.emptyList());

        List<AppointmentSlotAvailability> extraDaySlots = slotAvailabilityService
                .getAvailableSlots("service-uuid", at(EXTRA_DAY, 0, 0), null, null);
        List<AppointmentSlotAvailability> normalDaySlots = slotAvailabilityService
                .getAvailableSlots("service-uuid", at(NORMAL_SATURDAY, 0, 0), null, null);

        assertEquals(asList("09:00", "10:00", "17:00", "18:00"), startTimes(extraDaySlots));
        assertEquals(Integer.valueOf(2), extraDaySlots.get(0).getCapacity());
        assertEquals(Integer.valueOf(5), extraDaySlots.get(2).getCapacity());
        assertEquals(Integer.valueOf(5), extraDaySlots.get(2).getAvailable());
        assertEquals(asList("09:00", "10:00"), startTimes(normalDaySlots));
    }

    @Test
    public void shouldAddExtraCapacityToSlotsThatOverlapWeeklyWindow() {
        // weekly 9-11 (2 per slot) + extra 10-12 (1 per slot)
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(EXTRA_DAY, "10:00:00", "12:00:00", 1)));

        List<AppointmentSlotAvailability> slots = slotAvailabilityService
                .getAvailableSlots("service-uuid", at(EXTRA_DAY, 0, 0), null, null);

        assertEquals(asList("09:00", "10:00", "11:00"), startTimes(slots));
        assertEquals(Integer.valueOf(2), slots.get(0).getCapacity()); // weekly only
        assertEquals(Integer.valueOf(3), slots.get(1).getCapacity()); // weekly 2 + extra 1
        assertEquals(Integer.valueOf(3), slots.get(1).getAvailable());
        assertEquals(Integer.valueOf(1), slots.get(2).getCapacity()); // extra only
    }

    @Test
    public void shouldCombineWeeklyAndExtraCapacityForCapacityCheckWhenWindowsOverlap() {
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(EXTRA_DAY, "09:00:00", "10:00:00", 1)));
        when(appointmentDao.countOverlappingAppointmentsForService(eq(service), any(), any(Date.class),
                any(Date.class), any(), any())).thenReturn(2);

        Appointment appointment = new Appointment();
        appointment.setService(service);
        appointment.setStartDateTime(at(EXTRA_DAY, 9, 0));
        appointment.setEndDateTime(at(EXTRA_DAY, 10, 0));

        // weekly 2 + extra 1 = 3, 2 booked -> still room
        assertFalse(slotAvailabilityService.isSlotCapacityExceeded(appointment));
    }

    @Test
    public void shouldUseExtraWindowCapacityForSlotCapacityCheck() {
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(EXTRA_DAY, "17:00:00", "19:00:00", 1)));
        when(appointmentDao.countOverlappingAppointmentsForService(eq(service), any(), any(Date.class),
                any(Date.class), any(), any())).thenReturn(1);

        Appointment appointment = new Appointment();
        appointment.setService(service);
        appointment.setStartDateTime(at(EXTRA_DAY, 17, 0));
        appointment.setEndDateTime(at(EXTRA_DAY, 18, 0));

        // weekly/service capacity would be 2, extra window limits it to 1 -> already full
        assertTrue(slotAvailabilityService.isSlotCapacityExceeded(appointment));
    }

    @Test
    public void shouldFallBackToWeeklyCapacityOutsideExtraWindow() {
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(EXTRA_DAY, "17:00:00", "19:00:00", 1)));
        when(appointmentDao.countOverlappingAppointmentsForService(eq(service), any(), any(Date.class),
                any(Date.class), any(), any())).thenReturn(1);

        Appointment appointment = new Appointment();
        appointment.setService(service);
        appointment.setStartDateTime(at(EXTRA_DAY, 9, 0));
        appointment.setEndDateTime(at(EXTRA_DAY, 10, 0));

        assertFalse(slotAvailabilityService.isSlotCapacityExceeded(appointment));
    }

    @Test
    public void shouldUseSameCapacityInListAndBookingForExtraSlotOffTheWeeklyGrid() {
        // 60-minute slots, weekly 9-11 (2 per slot), extra 10:05-11:05 with limit 1; the 10:00 slot holds 1 booking
        service.setMaxAppointmentsPerSlot(1);
        when(serviceAdditionalAvailabilityDao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(EXTRA_DAY, "10:05:00", "11:05:00", 1)));
        when(appointmentDao.countOverlappingAppointmentsForService(eq(service), any(), any(Date.class),
                any(Date.class), any(), any())).thenReturn(1);

        Appointment appointment = new Appointment();
        appointment.setService(service);
        appointment.setStartDateTime(at(EXTRA_DAY, 10, 5));
        appointment.setEndDateTime(at(EXTRA_DAY, 11, 5));

        // the 10:05 slot only has the extra window's capacity (1), which the overlapping booking fills
        assertTrue(slotAvailabilityService.isSlotCapacityExceeded(appointment));
    }

    private ServiceAdditionalAvailability additional(LocalDate date, String start, String end, Integer perSlot) {
        ServiceAdditionalAvailability availability = new ServiceAdditionalAvailability();
        availability.setService(service);
        availability.setAvailabilityDate(java.sql.Date.valueOf(date));
        availability.setStartTime(Time.valueOf(start));
        availability.setEndTime(Time.valueOf(end));
        availability.setMaxAppointmentsPerSlot(perSlot);
        return availability;
    }

    private static Date at(LocalDate date, int hour, int minute) {
        return Date.from(LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), hour, minute)
                .atZone(ZoneId.systemDefault()).toInstant());
    }

    private static boolean sameDay(Date date, LocalDate expected) {
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().equals(expected);
    }

    private static List<String> startTimes(List<AppointmentSlotAvailability> slots) {
        return slots.stream()
                .map(slot -> slot.getStartDateTime().toInstant().atZone(ZoneId.systemDefault())
                        .toLocalTime().toString())
                .collect(Collectors.toList());
    }

    private static List<String> asList(String... values) {
        return java.util.Arrays.asList(values);
    }
}
