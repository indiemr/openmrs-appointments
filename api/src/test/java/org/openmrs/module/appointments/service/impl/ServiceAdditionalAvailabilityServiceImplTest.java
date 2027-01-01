package org.openmrs.module.appointments.service.impl;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.runners.MockitoJUnitRunner;
import org.openmrs.api.APIException;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;

import java.sql.Time;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class ServiceAdditionalAvailabilityServiceImplTest {

    private static final LocalDate FUTURE_DATE = LocalDate.now().plusDays(10);

    @Mock
    private ServiceAdditionalAvailabilityDao dao;

    private ServiceAdditionalAvailabilityServiceImpl availabilityService;

    private AppointmentServiceDefinition service;

    @Before
    public void setUp() {
        availabilityService = new ServiceAdditionalAvailabilityServiceImpl(dao);
        service = new AppointmentServiceDefinition();
        service.setAppointmentServiceId(1);
        service.setVoided(false);
    }

    @Test
    public void shouldSaveValidAdditionalAvailability() {
        ServiceAdditionalAvailability availability = additional(FUTURE_DATE, "17:00:00", "19:00:00");
        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Collections.emptyList());
        when(dao.save(availability)).thenReturn(availability);

        List<ServiceAdditionalAvailability> saved = availabilityService.save(Collections.singletonList(availability));

        assertEquals(1, saved.size());
        verify(dao).save(availability);
    }

    @Test
    public void shouldRejectEndTimeNotAfterStartTime() {
        assertRejected(Collections.singletonList(additional(FUTURE_DATE, "19:00:00", "17:00:00")),
                "endTime must be after startTime");
    }

    @Test
    public void shouldRejectAvailabilityInThePast() {
        assertRejected(Collections.singletonList(additional(LocalDate.now().minusDays(1), "17:00:00", "19:00:00")),
                "already ended");
    }

    @Test
    public void shouldRejectOverlapWithExistingAdditionalAvailability() {
        when(dao.findForServiceOnDate(eq(service), any(Date.class)))
                .thenReturn(Collections.singletonList(additional(FUTURE_DATE, "16:00:00", "18:00:00")));

        assertRejected(Collections.singletonList(additional(FUTURE_DATE, "17:00:00", "19:00:00")), "already has extra time");
    }

    @Test
    public void shouldRejectOverlapWithinSameRequest() {
        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Collections.emptyList());

        assertRejected(Arrays.asList(additional(FUTURE_DATE, "17:00:00", "19:00:00"),
                additional(FUTURE_DATE, "18:00:00", "20:00:00")), "already has extra time");
    }

    @Test
    public void shouldRejectWindowShorterThanOneSlot() {
        service.setDurationMins(15);
        assertRejected(Collections.singletonList(additional(FUTURE_DATE, "20:00:00", "20:10:00")), "at least 15 minutes");
    }

    @Test
    public void shouldKeepOriginalWhenUpdateOverlapsAnotherAdditionalAvailability() {
        ServiceAdditionalAvailability original = additional(FUTURE_DATE, "20:00:00", "21:00:00");
        original.setUuid("original-uuid");
        ServiceAdditionalAvailability other = additional(FUTURE_DATE, "17:00:00", "19:00:00");
        other.setUuid("other-uuid");
        when(dao.getByUuid("original-uuid")).thenReturn(original);
        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Arrays.asList(original, other));

        try {
            availabilityService.update("original-uuid", additional(FUTURE_DATE, "18:00:00", "19:30:00"));
            fail("Expected APIException");
        } catch (APIException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("already has extra time"));
        }

        assertEquals(Time.valueOf("20:00:00"), original.getStartTime());
        assertEquals(Time.valueOf("21:00:00"), original.getEndTime());
        verify(dao, never()).save(any());
    }

    @Test
    public void shouldUpdateWhenOnlyOverlappingItself() {
        ServiceAdditionalAvailability original = additional(FUTURE_DATE, "20:00:00", "21:00:00");
        original.setUuid("original-uuid");
        when(dao.getByUuid("original-uuid")).thenReturn(original);
        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Collections.singletonList(original));
        when(dao.save(original)).thenReturn(original);

        ServiceAdditionalAvailability changes = additional(FUTURE_DATE, "20:00:00", "22:00:00");
        changes.setMaxAppointmentsPerSlot(3);
        availabilityService.update("original-uuid", changes);

        assertEquals(Time.valueOf("22:00:00"), original.getEndTime());
        assertEquals(Integer.valueOf(3), original.getMaxAppointmentsPerSlot());
        verify(dao).save(original);
    }

    private void assertRejected(List<ServiceAdditionalAvailability> request, String expectedMessagePart) {
        try {
            availabilityService.save(request);
            fail("Expected APIException");
        } catch (APIException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedMessagePart));
        }
        verify(dao, never()).save(any());
    }

    @Test
    public void shouldSaveNoneAndNameTheServiceWhenOneOfSeveralOverlaps() {
        service.setName("General");
        AppointmentServiceDefinition dental = new AppointmentServiceDefinition();
        dental.setAppointmentServiceId(2);
        dental.setName("Dental");
        dental.setVoided(false);

        ServiceAdditionalAvailability existingDental = additional(FUTURE_DATE, "17:00:00", "18:00:00");
        existingDental.setService(dental);
        existingDental.setUuid("existing-dental");
        ServiceAdditionalAvailability general = additional(FUTURE_DATE, "17:00:00", "18:00:00");
        ServiceAdditionalAvailability newDental = additional(FUTURE_DATE, "17:00:00", "18:00:00");
        newDental.setService(dental);

        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Collections.emptyList());
        when(dao.findForServiceOnDate(eq(dental), any(Date.class)))
                .thenReturn(Collections.singletonList(existingDental));

        try {
            availabilityService.save(Arrays.asList(general, newDental));
            fail("Expected APIException");
        } catch (APIException e) {
            assertEquals("Dental: already has extra time 17:00–18:00 on this date", e.getMessage());
        }
        verify(dao, never()).save(any());
    }

    private ServiceAdditionalAvailability additional(LocalDate date, String start, String end) {
        ServiceAdditionalAvailability availability = new ServiceAdditionalAvailability();
        availability.setService(service);
        availability.setAvailabilityDate(java.sql.Date.valueOf(date));
        availability.setStartTime(Time.valueOf(start));
        availability.setEndTime(Time.valueOf(end));
        return availability;
    }
}
