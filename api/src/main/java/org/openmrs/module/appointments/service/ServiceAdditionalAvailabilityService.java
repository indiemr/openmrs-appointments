package org.openmrs.module.appointments.service;

import org.openmrs.annotation.Authorized;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

import static org.openmrs.module.appointments.constants.PrivilegeConstants.ADD_APPOINTMENT_ADDITIONAL_AVAILABILITY;
import static org.openmrs.module.appointments.constants.PrivilegeConstants.DELETE_APPOINTMENT_ADDITIONAL_AVAILABILITY;
import static org.openmrs.module.appointments.constants.PrivilegeConstants.GET_APPOINTMENT_ADDITIONAL_AVAILABILITY;

public interface ServiceAdditionalAvailabilityService {

    @Transactional
    @Authorized({ADD_APPOINTMENT_ADDITIONAL_AVAILABILITY})
    List<ServiceAdditionalAvailability> save(List<ServiceAdditionalAvailability> additionalAvailabilities);

    @Transactional
    @Authorized({ADD_APPOINTMENT_ADDITIONAL_AVAILABILITY})
    ServiceAdditionalAvailability update(String uuid, ServiceAdditionalAvailability changes);

    @Transactional(readOnly = true)
    @Authorized({GET_APPOINTMENT_ADDITIONAL_AVAILABILITY})
    ServiceAdditionalAvailability getByUuid(String uuid);

    @Transactional(readOnly = true)
    @Authorized({GET_APPOINTMENT_ADDITIONAL_AVAILABILITY})
    List<ServiceAdditionalAvailability> search(AppointmentServiceDefinition service, Date fromDate, Date toDate,
                                               boolean includeVoided);

    @Transactional
    @Authorized({DELETE_APPOINTMENT_ADDITIONAL_AVAILABILITY})
    void voidAdditionalAvailability(ServiceAdditionalAvailability additionalAvailability, String voidReason);
}
