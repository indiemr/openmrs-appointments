package org.openmrs.module.appointments.web.mapper;

import org.apache.commons.lang.StringUtils;
import org.openmrs.api.APIException;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.service.AppointmentServiceDefinitionService;
import org.openmrs.module.appointments.web.contract.ServiceAdditionalAvailabilityRequest;
import org.openmrs.module.appointments.web.contract.ServiceAdditionalAvailabilityResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class ServiceAdditionalAvailabilityMapper {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATETIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @Autowired
    private AppointmentServiceDefinitionService appointmentServiceDefinitionService;

    public ServiceAdditionalAvailability fromRequest(ServiceAdditionalAvailabilityRequest request) {
        if (request == null) {
            throw new APIException("Request body is required");
        }
        requireNotBlank(request.getServiceUuid(), "serviceUuid");
        requireNotBlank(request.getDate(), "date");
        requireNotBlank(request.getStartTime(), "startTime");
        requireNotBlank(request.getEndTime(), "endTime");

        AppointmentServiceDefinition service = appointmentServiceDefinitionService
                .getAppointmentServiceByUuid(request.getServiceUuid());
        if (service == null) {
            throw new APIException("Invalid service or service not found");
        }

        ServiceAdditionalAvailability availability = changesFromRequest(request);
        availability.setService(service);
        return availability;
    }

    public ServiceAdditionalAvailability changesFromRequest(ServiceAdditionalAvailabilityRequest request) {
        if (request == null) {
            throw new APIException("Request body is required");
        }
        requireNotBlank(request.getDate(), "date");
        requireNotBlank(request.getStartTime(), "startTime");
        requireNotBlank(request.getEndTime(), "endTime");

        ServiceAdditionalAvailability availability = new ServiceAdditionalAvailability();
        availability.setAvailabilityDate(java.sql.Date.valueOf(parseDate(request.getDate(), "date")));
        availability.setStartTime(Time.valueOf(parseTime(request.getStartTime(), "startTime")));
        availability.setEndTime(Time.valueOf(parseTime(request.getEndTime(), "endTime")));
        availability.setMaxAppointmentsPerSlot(request.getMaxAppointmentsPerSlot());
        return availability;
    }

    public ServiceAdditionalAvailabilityResponse constructResponse(ServiceAdditionalAvailability availability) {
        ServiceAdditionalAvailabilityResponse response = new ServiceAdditionalAvailabilityResponse();
        response.setUuid(availability.getUuid());
        if (availability.getService() != null) {
            response.setServiceUuid(availability.getService().getUuid());
            response.setServiceName(availability.getService().getName());
        }
        response.setDate(formatDate(availability.getAvailabilityDate()));
        response.setStartTime(formatTime(availability.getStartTime()));
        response.setEndTime(formatTime(availability.getEndTime()));
        response.setMaxAppointmentsPerSlot(availability.getMaxAppointmentsPerSlot());
        response.setVoided(availability.getVoided());
        if (availability.getDateCreated() != null) {
            response.setDateCreated(DATETIME_FORMATTER.format(
                    availability.getDateCreated().toInstant().atZone(ZoneOffset.UTC)));
        }
        if (availability.getCreator() != null) {
            response.setCreatorName(availability.getCreator().getUsername());
        }
        return response;
    }

    public List<ServiceAdditionalAvailabilityResponse> constructResponse(List<ServiceAdditionalAvailability> availabilities) {
        return availabilities.stream().map(this::constructResponse).collect(Collectors.toList());
    }

    /** Parses an optional yyyy-MM-dd query parameter; returns null when blank. */
    public Date parseOptionalDate(String value, String field) {
        return StringUtils.isBlank(value) ? null : java.sql.Date.valueOf(parseDate(value, field));
    }

    private static void requireNotBlank(String value, String field) {
        if (StringUtils.isBlank(value)) {
            throw new APIException(field + " is required");
        }
    }

    private static LocalDate parseDate(String value, String field) {
        try {
            return LocalDate.parse(value, DATE_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new APIException(field + " must be in yyyy-MM-dd format");
        }
    }

    private static LocalTime parseTime(String value, String field) {
        try {
            return LocalTime.parse(value, TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new APIException(field + " must be in HH:mm format");
        }
    }

    private static String formatDate(Date date) {
        if (date == null) {
            return null;
        }
        LocalDate localDate = date instanceof java.sql.Date
                ? ((java.sql.Date) date).toLocalDate()
                : date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return localDate.format(DATE_FORMATTER);
    }

    private static String formatTime(Time time) {
        return time != null ? time.toLocalTime().format(TIME_FORMATTER) : null;
    }
}
