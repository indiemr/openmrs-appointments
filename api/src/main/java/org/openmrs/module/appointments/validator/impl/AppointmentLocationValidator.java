package org.openmrs.module.appointments.validator.impl;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Location;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.validator.AppointmentValidator;

import java.util.List;

public class AppointmentLocationValidator implements AppointmentValidator {

    @Override
    public void validate(Appointment appointment, List<String> errors) {
        if (appointment == null) {
            return;
        }
        Location location = appointment.getLocation();
        if (location == null) {
            errors.add("Appointment cannot be created without Location");
            return;
        }
        Location serviceLocation = appointment.getService() != null ? appointment.getService().getLocation() : null;
        if (serviceLocation != null && !StringUtils.equals(serviceLocation.getUuid(), location.getUuid())) {
            errors.add("Appointment location must be the appointment service's clinic");
        }
    }
}
