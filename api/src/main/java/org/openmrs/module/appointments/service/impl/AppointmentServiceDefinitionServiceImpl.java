package org.openmrs.module.appointments.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.api.APIException;
import org.openmrs.api.LocationService;
import org.openmrs.api.context.Context;
import org.openmrs.module.appointments.dao.AppointmentServiceDao;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentServiceSearchParams;
import org.openmrs.module.appointments.model.AppointmentServiceType;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.openmrs.module.appointments.model.ServiceWeeklyAvailability;
import org.openmrs.module.appointments.model.AppointmentServiceAttribute;
import org.openmrs.module.appointments.service.AppointmentServiceDefinitionService;
import org.openmrs.module.appointments.service.AppointmentsService;
import org.openmrs.module.appointments.util.AppointmentServiceLocationUtil;
import org.openmrs.module.appointments.util.AppointmentStatusUtil;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
@Transactional
public class AppointmentServiceDefinitionServiceImpl implements AppointmentServiceDefinitionService {

    static final int MAX_SERVICE_NAME_LENGTH = 255;

    AppointmentServiceDao appointmentServiceDao;

    AppointmentsService appointmentsService;

    public void setAppointmentServiceDao(AppointmentServiceDao appointmentServiceDao) {
        this.appointmentServiceDao = appointmentServiceDao;
    }

    public void setAppointmentsService(AppointmentsService appointmentsService) {
        this.appointmentsService = appointmentsService;
    }
    private LocationService getLocationService() {
        return Context.getLocationService();
    }

    @Override
    public AppointmentServiceDefinition save(AppointmentServiceDefinition appointmentServiceDefinition) {
        String name = appointmentServiceDefinition.getName();
        if (StringUtils.isBlank(name)) {
            throw new APIException("Appointment Service name is required");
        }
        if (name.length() > MAX_SERVICE_NAME_LENGTH) {
            throw new APIException("Appointment Service name must be at most " + MAX_SERVICE_NAME_LENGTH + " characters");
        }
        AppointmentServiceDefinition service = appointmentServiceDao.getNonVoidedAppointmentServiceByName(appointmentServiceDefinition.getName(), appointmentServiceDefinition.getProvider());
        if(service != null && !service.getUuid().equals(appointmentServiceDefinition.getUuid())) {
            throw new RuntimeException("The service '" + appointmentServiceDefinition.getName() + "' is already present");
        }
        return appointmentServiceDao.save(appointmentServiceDefinition);
    }

    @Override
    public List<AppointmentServiceDefinition> getAllAppointmentServices(boolean includeVoided) {
        Location sessionLocation = Context.getUserContext().getLocation();
        if (sessionLocation == null) {
            return appointmentServiceDao.getAllAppointmentServices(includeVoided, null);
        }

        List<String> allowedLocationIds = AppointmentServiceLocationUtil
            .getSelfAndDescendantLocationUuids(sessionLocation, getLocationService());
    return appointmentServiceDao.getAllAppointmentServices(includeVoided, allowedLocationIds);
}

    @Override
    public AppointmentServiceDefinition getAppointmentServiceByUuid(String uuid) {
        return appointmentServiceDao.getAppointmentServiceByUuid(uuid);
    }

    @Override
    public List<AppointmentServiceDefinition> search(AppointmentServiceSearchParams searchParams) {
        return appointmentServiceDao.search(searchParams);
    }

    @Override
    public AppointmentServiceDefinition voidAppointmentService(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        List<Appointment> allFutureAppointmentsForService = appointmentsService.getAllFutureAppointmentsForService(appointmentServiceDefinition);
        if (allFutureAppointmentsForService.size() > 0) {
            throw new RuntimeException("Please cancel all future appointments for this service to proceed. After deleting this service, you will not be able to see any appointments for it");
        }
        setVoidInfoForAppointmentService(appointmentServiceDefinition, voidReason);
        return appointmentServiceDao.save(appointmentServiceDefinition);
    }

    @Override
    public AppointmentServiceType getAppointmentServiceTypeByUuid(String serviceTypeUuid) {
        return appointmentServiceDao.getAppointmentServiceTypeByUuid(serviceTypeUuid);
    }

    @Override
    public Integer calculateCurrentLoad(AppointmentServiceDefinition appointmentServiceDefinition, Date startDateTime, Date endDateTime) {
        List<AppointmentStatus> includeStatus = new ArrayList<>();
        includeStatus.add(AppointmentStatus.CheckedIn);
        includeStatus.add(AppointmentStatus.Completed);
        includeStatus.addAll(AppointmentStatusUtil.confirmedStatuses());
        List<Appointment> appointmentsForService = appointmentsService
                .getAppointmentsForService(appointmentServiceDefinition, startDateTime, endDateTime, includeStatus);
        return appointmentsForService.size();
    }

    private void setVoidInfoForAppointmentService(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        setVoidInfoForService(appointmentServiceDefinition, voidReason);
        setVoidInfoForWeeklyAvailability(appointmentServiceDefinition, voidReason);
        setVoidInfoForServiceTypes(appointmentServiceDefinition, voidReason);
        setVoidInfoForAttributes(appointmentServiceDefinition, voidReason);
    }

    private void setVoidInfoForService(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        appointmentServiceDefinition.setVoided(true);
        appointmentServiceDefinition.setDateVoided(new Date());
        appointmentServiceDefinition.setVoidedBy(Context.getAuthenticatedUser());
        appointmentServiceDefinition.setVoidReason(voidReason);
    }

    private void setVoidInfoForServiceTypes(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        for (AppointmentServiceType appointmentServiceType : appointmentServiceDefinition.getServiceTypes()) {
            appointmentServiceType.setVoided(true);
            appointmentServiceType.setDateVoided(new Date());
            appointmentServiceType.setVoidedBy(Context.getAuthenticatedUser());
            appointmentServiceType.setVoidReason(voidReason);
        }
    }

    private void setVoidInfoForWeeklyAvailability(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        for (ServiceWeeklyAvailability serviceWeeklyAvailability : appointmentServiceDefinition.getWeeklyAvailability()) {
            serviceWeeklyAvailability.setVoided(true);
            serviceWeeklyAvailability.setDateVoided(new Date());
            serviceWeeklyAvailability.setVoidedBy(Context.getAuthenticatedUser());
            serviceWeeklyAvailability.setVoidReason(voidReason);
        }
    }

    private void setVoidInfoForAttributes(AppointmentServiceDefinition appointmentServiceDefinition, String voidReason) {
        for (AppointmentServiceAttribute attribute : appointmentServiceDefinition.getAttributes()) {
            attribute.setVoided(true);
            attribute.setDateVoided(new Date());
            attribute.setVoidedBy(Context.getAuthenticatedUser());
            attribute.setVoidReason(voidReason);
        }
    }

}
