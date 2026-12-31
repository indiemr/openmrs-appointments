package org.openmrs.module.appointments.dao;

import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;

import java.util.Date;
import java.util.List;

public interface ServiceAdditionalAvailabilityDao {

    ServiceAdditionalAvailability save(ServiceAdditionalAvailability additionalAvailability);

    ServiceAdditionalAvailability getByUuid(String uuid);

    List<ServiceAdditionalAvailability> search(AppointmentServiceDefinition service, Date fromDate, Date toDate,
                                               boolean includeVoided);

    List<ServiceAdditionalAvailability> findForServiceOnDate(AppointmentServiceDefinition service, Date date);
}
