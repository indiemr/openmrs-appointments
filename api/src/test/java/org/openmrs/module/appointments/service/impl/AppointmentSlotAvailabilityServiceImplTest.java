package org.openmrs.module.appointments.service.impl;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.openmrs.Location;
import org.openmrs.Provider;
import org.openmrs.module.appointments.dao.AppointmentDao;
import org.openmrs.module.appointments.dao.AppointmentHoldDao;
import org.openmrs.module.appointments.dao.AppointmentServiceDao;
import org.openmrs.module.appointments.dao.AppointmentUnavailabilityDao;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentSlotAvailability;
import org.openmrs.module.appointments.model.AppointmentUnavailability;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class AppointmentSlotAvailabilityServiceImplTest {

    private static final String SERVICE_UUID = "service-uuid";
    private static final String PATIENT_UUID = "patient-uuid";
    private static final LocalDate DAY = LocalDate.of(2108, 8, 18);

    @Mock
    private AppointmentServiceDao appointmentServiceDao;
    @Mock
    private AppointmentDao appointmentDao;
    @Mock
    private AppointmentHoldDao appointmentHoldDao;
    @Mock
    private AppointmentUnavailabilityDao appointmentUnavailabilityDao;

    private AppointmentSlotAvailabilityServiceImpl slotService;
    private AppointmentServiceDefinition service;
    private Provider doctor;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        slotService = new AppointmentSlotAvailabilityServiceImpl();
        slotService.setAppointmentServiceDao(appointmentServiceDao);
        slotService.setAppointmentDao(appointmentDao);
        slotService.setAppointmentHoldDao(appointmentHoldDao);
        slotService.setAppointmentUnavailabilityDao(appointmentUnavailabilityDao);

        doctor = new Provider(9);
        service = new AppointmentServiceDefinition();
        service.setAppointmentServiceId(12);
        service.setUuid(SERVICE_UUID);
        service.setProvider(doctor);
        service.setStartTime(Time.valueOf("12:00:00"));
        service.setEndTime(Time.valueOf("13:00:00"));
        service.setDurationMins(15);
        service.setMaxAppointmentsPerSlot(2);
        when(appointmentServiceDao.getAppointmentServiceByUuid(SERVICE_UUID)).thenReturn(service);
    }

    @Test
    public void shouldCountAppointmentsAndHoldsInEverySlotTheyOverlap() {
        doctorIsBooked(period("12:00", "12:15"), period("12:10", "12:35"));
        holdsExist(period("12:30", "12:45"));

        List<AppointmentSlotAvailability> slots = availableSlots();

        assertEquals(Arrays.asList(2, 1, 2, 0), booked(slots));
        assertEquals(Arrays.asList(0, 1, 0, 2), available(slots));
    }

    @Test
    public void shouldNotCountAppointmentThatOnlyTouchesTheSlotEdge() {
        doctorIsBooked(period("11:30", "12:00"), period("12:15", "12:30"), period("13:00", "13:15"));

        assertEquals(Arrays.asList(0, 1, 0, 0), booked(availableSlots()));
    }

    @Test
    public void shouldCountTwoAppointmentsWithTheSameTimesAsTwo() {
        doctorIsBooked(period("12:00", "12:15"), period("12:00", "12:15"), period("12:00", "12:15"));

        List<AppointmentSlotAvailability> slots = availableSlots();

        assertEquals(Integer.valueOf(3), slots.get(0).getBooked());
        assertEquals(Integer.valueOf(0), slots.get(0).getAvailable());
    }

    @Test
    public void shouldReadAppointmentsAndHoldsOnceForTheWholeDay() {
        service.setDurationMins(5);
        service.setEndTime(Time.valueOf("18:00:00"));

        assertEquals(72, availableSlots().size());

        verify(appointmentDao, times(1)).getOverlappingAppointmentTimesForProvider(
                eq(doctor), eq(at("12:00")), eq(at("18:00")), eq(null), anyList());
        verify(appointmentHoldDao, times(1)).getUnexpiredOverlappingTimes(service, at("12:00"), at("18:00"));
        verify(appointmentDao, never()).countOverlappingAppointmentsForProvider(any(), any(), any(), any(), any());
        verify(appointmentHoldDao, never()).countUnexpiredOverlapping(any(), any(), any(), any());
    }

    @Test
    public void shouldReadOnceWhenTheDayHasTwoSessions() {
        service.setWeeklyAvailability(new HashSet<>(Arrays.asList(
                session(1, "17:00:00", "18:00:00"), session(2, "09:00:00", "10:00:00"))));
        doctorIsBooked(period("09:00", "09:15"), period("17:45", "18:00"));

        List<AppointmentSlotAvailability> slots = availableSlots();

        assertEquals(8, slots.size());
        assertEquals(2, booked(slots).stream().mapToInt(Integer::intValue).sum());
        verify(appointmentDao, times(1)).getOverlappingAppointmentTimesForProvider(
                eq(doctor), eq(at("09:00")), eq(at("18:00")), eq(null), anyList());
    }

    @Test
    public void shouldCountByServiceWhenTheServiceHasNoDoctor() {
        service.setProvider(null);
        when(appointmentDao.getOverlappingAppointmentTimesForService(eq(service), any(), any(), any(), anyList()))
                .thenReturn(Collections.singletonList(period("12:00", "12:15")));

        assertEquals(Arrays.asList(1, 0, 0, 0), booked(availableSlots()));

        verify(appointmentDao, never()).getOverlappingAppointmentTimesForProvider(any(), any(), any(), any(), any());
    }

    @Test
    public void shouldLeaveOutTheAppointmentBeingRescheduled() {
        slotService.getAvailableSlots(SERVICE_UUID, date(), "appointment-uuid", null);

        verify(appointmentDao).getOverlappingAppointmentTimesForProvider(
                eq(doctor), any(), any(), eq("appointment-uuid"), anyList());
    }

    @Test
    public void shouldShowBlockedSlotsWithNothingBookedOrAvailable() {
        blockTime("12:00:00", "12:30:00");
        doctorIsBooked(period("12:15", "12:45"));

        List<AppointmentSlotAvailability> slots = availableSlots();

        assertEquals(Arrays.asList(true, true, false, false),
                slots.stream().map(AppointmentSlotAvailability::getBlocked).collect(Collectors.toList()));
        assertEquals(Arrays.asList(0, 0, 1, 0), booked(slots));
        assertEquals(Arrays.asList(0, 0, 1, 2), available(slots));
    }

    @Test
    public void shouldNotReadAppointmentsWhenTheWholeDayIsBlocked() {
        blockTime("00:00:00", "23:59:00");

        assertEquals(4, availableSlots().size());

        verifyNoInteractions(appointmentDao, appointmentHoldDao);
    }

    @Test
    public void shouldShowNoSpaceWhenThePatientIsBusyButKeepTheBookedCount() {
        Appointment patientAppointment = new Appointment();
        patientAppointment.setStartDateTime(at("12:15"));
        patientAppointment.setEndDateTime(at("12:30"));
        when(appointmentDao.getOverlappingAppointmentsForPatient(eq(PATIENT_UUID), any(), any(), any(), anyList()))
                .thenReturn(Collections.singletonList(patientAppointment));

        List<AppointmentSlotAvailability> slots = slotService.getAvailableSlots(SERVICE_UUID, date(), null, PATIENT_UUID);

        assertEquals(Arrays.asList(0, 0, 0, 0), booked(slots));
        assertEquals(Arrays.asList(2, 0, 2, 2), available(slots));
    }

    @Test
    public void shouldGiveTheSameCountsAsOneQueryPerSlot() {
        Random random = new Random(20261218);
        for (int day = 0; day < 200; day++) {
            service.setDurationMins(new int[]{5, 10, 15, 30, 45, 60}[random.nextInt(6)]);
            service.setEndTime(Time.valueOf("18:00:00"));
            List<Date[]> appointments = randomTimes(random, random.nextInt(80));
            List<Date[]> holds = randomTimes(random, random.nextInt(5));
            // the DAO returns only what overlaps the range it is asked for
            doAnswer(call -> overlapping(appointments, call.getArgument(1), call.getArgument(2)))
                    .when(appointmentDao).getOverlappingAppointmentTimesForProvider(any(), any(), any(), any(), anyList());
            doAnswer(call -> overlapping(holds, call.getArgument(1), call.getArgument(2)))
                    .when(appointmentHoldDao).getUnexpiredOverlappingTimes(any(), any(), any());

            List<AppointmentSlotAvailability> slots = availableSlots();

            assertTrue(slots.size() > 0);
            for (AppointmentSlotAvailability slot : slots) {
                int perSlotCount = overlapping(appointments, slot.getStartDateTime(), slot.getEndDateTime()).size()
                        + overlapping(holds, slot.getStartDateTime(), slot.getEndDateTime()).size();
                assertEquals("day " + day + ", slot " + slot.getStartDateTime(),
                        Integer.valueOf(perSlotCount), slot.getBooked());
                assertEquals(Integer.valueOf(Math.max(2 - perSlotCount, 0)), slot.getAvailable());
            }
        }
    }

    // what "start_date_time < slotEnd and end_date_time > slotStart" selects
    private List<Date[]> overlapping(List<Date[]> all, Date start, Date end) {
        return all.stream()
                .filter(t -> t[0].getTime() < end.getTime() && t[1].getTime() > start.getTime())
                .collect(Collectors.toList());
    }

    private List<Date[]> randomTimes(Random random, int count) {
        List<Date[]> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            LocalDateTime start = DAY.atTime(10, 0).plusMinutes(random.nextInt(9 * 60));
            result.add(new Date[]{toDate(start), toDate(start.plusMinutes(random.nextInt(120)))});
        }
        return result;
    }

    private List<AppointmentSlotAvailability> availableSlots() {
        return slotService.getAvailableSlots(SERVICE_UUID, date(), null, null);
    }

    private void doctorIsBooked(Date[]... bookedTimes) {
        when(appointmentDao.getOverlappingAppointmentTimesForProvider(eq(doctor), any(), any(), any(), anyList()))
                .thenReturn(Arrays.asList(bookedTimes));
    }

    private void holdsExist(Date[]... heldTimes) {
        when(appointmentHoldDao.getUnexpiredOverlappingTimes(eq(service), any(), any()))
                .thenReturn(Arrays.asList(heldTimes));
    }

    private void blockTime(String startTime, String endTime) {
        Location location = new Location(21);
        service.setLocation(location);
        AppointmentUnavailability block = new AppointmentUnavailability();
        block.setLocation(location);
        block.setStartDate(java.sql.Date.valueOf(DAY));
        block.setStartTime(Time.valueOf(startTime));
        block.setEndDate(java.sql.Date.valueOf(DAY));
        block.setEndTime(Time.valueOf(endTime));
        when(appointmentUnavailabilityDao.findOverlappingForServiceOnDate(any(), any(), any(), any(), any()))
                .thenReturn(Collections.singletonList(block));
    }

    private ServiceWeeklyAvailability session(int id, String startTime, String endTime) {
        ServiceWeeklyAvailability session = new ServiceWeeklyAvailability();
        session.setServiceWeeklyAvailabilityId(id);
        session.setUuid("session-" + id);
        session.setDayOfWeek(DayOfWeek.from(DAY));
        session.setStartTime(Time.valueOf(startTime));
        session.setEndTime(Time.valueOf(endTime));
        session.setVoided(false);
        return session;
    }

    private List<Integer> booked(List<AppointmentSlotAvailability> slots) {
        return slots.stream().map(AppointmentSlotAvailability::getBooked).collect(Collectors.toList());
    }

    private List<Integer> available(List<AppointmentSlotAvailability> slots) {
        return slots.stream().map(AppointmentSlotAvailability::getAvailable).collect(Collectors.toList());
    }

    // the database returns java.sql.Timestamp
    private Date[] period(String start, String end) {
        return new Date[]{new Timestamp(at(start).getTime()), new Timestamp(at(end).getTime())};
    }

    private Date at(String time) {
        return toDate(LocalDateTime.parse(DAY + "T" + time));
    }

    private Date toDate(LocalDateTime dateTime) {
        return new Date(Timestamp.valueOf(dateTime).getTime());
    }

    private Date date() {
        return toDate(DAY.atStartOfDay());
    }
}
