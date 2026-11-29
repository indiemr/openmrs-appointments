package org.openmrs.module.appointments.validator.impl;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AppointmentLocationValidatorTest {

    private AppointmentLocationValidator validator;
    private List<String> errors;

    @Before
    public void setUp() {
        validator = new AppointmentLocationValidator();
        errors = new ArrayList<>();
    }

    @Test
    public void shouldAcceptAppointmentAtItsServicesClinic() {
        validator.validate(appointment("nysha-clinic", "nysha-clinic"), errors);
        assertTrue(errors.isEmpty());
    }

    @Test
    public void shouldRejectAppointmentWithoutLocation() {
        validator.validate(appointment(null, "nysha-clinic"), errors);
        assertEquals(1, errors.size());
        assertEquals("Appointment cannot be created without Location", errors.get(0));
    }

    @Test
    public void shouldRejectAppointmentAtAnotherClinic() {
        validator.validate(appointment("nh-clinic", "nysha-clinic"), errors);
        assertEquals(1, errors.size());
        assertEquals("Appointment location must be the appointment service's clinic", errors.get(0));
    }

    @Test
    public void shouldAcceptLocationWhenServiceHasNoClinic() {
        validator.validate(appointment("nysha-clinic", null), errors);
        assertTrue(errors.isEmpty());
    }

    private Appointment appointment(String locationUuid, String serviceLocationUuid) {
        Appointment appointment = new Appointment();
        AppointmentServiceDefinition service = new AppointmentServiceDefinition();
        service.setLocation(location(serviceLocationUuid));
        appointment.setService(service);
        appointment.setLocation(location(locationUuid));
        return appointment;
    }

    private Location location(String uuid) {
        if (uuid == null) {
            return null;
        }
        Location location = new Location();
        location.setUuid(uuid);
        return location;
    }
}
