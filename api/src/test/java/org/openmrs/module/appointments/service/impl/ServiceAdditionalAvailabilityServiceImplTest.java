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

        assertRejected(Collections.singletonList(additional(FUTURE_DATE, "17:00:00", "19:00:00")), "overlaps");
    }

    @Test
    public void shouldRejectOverlapWithinSameRequest() {
        when(dao.findForServiceOnDate(eq(service), any(Date.class))).thenReturn(Collections.emptyList());

        assertRejected(Arrays.asList(additional(FUTURE_DATE, "17:00:00", "19:00:00"),
                additional(FUTURE_DATE, "18:00:00", "20:00:00")), "overlaps");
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

    private ServiceAdditionalAvailability additional(LocalDate date, String start, String end) {
        ServiceAdditionalAvailability availability = new ServiceAdditionalAvailability();
        availability.setService(service);
        availability.setAvailabilityDate(java.sql.Date.valueOf(date));
        availability.setStartTime(Time.valueOf(start));
        availability.setEndTime(Time.valueOf(end));
        return availability;
    }
}
