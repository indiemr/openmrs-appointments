package org.openmrs.module.appointments.service.impl;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.service.ServiceAdditionalAvailabilityService;
import org.openmrs.module.appointments.util.AppointmentServiceCapacityUtil;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Transactional
public class ServiceAdditionalAvailabilityServiceImpl implements ServiceAdditionalAvailabilityService {

    private final Log log = LogFactory.getLog(this.getClass());

    private final ServiceAdditionalAvailabilityDao additionalAvailabilityDao;

    public ServiceAdditionalAvailabilityServiceImpl(ServiceAdditionalAvailabilityDao additionalAvailabilityDao) {
        this.additionalAvailabilityDao = additionalAvailabilityDao;
    }

    @Override
    public List<ServiceAdditionalAvailability> save(List<ServiceAdditionalAvailability> additionalAvailabilities) {
        if (additionalAvailabilities == null || additionalAvailabilities.isEmpty()) {
            throw new APIException("Request must contain at least one additional availability");
        }
        for (int i = 0; i < additionalAvailabilities.size(); i++) {
            validate(additionalAvailabilities.get(i), messagePrefix(additionalAvailabilities.get(i), i),
                    additionalAvailabilities.subList(0, i));
        }
        List<ServiceAdditionalAvailability> saved = new ArrayList<>();
        for (ServiceAdditionalAvailability availability : additionalAvailabilities) {
            saved.add(additionalAvailabilityDao.save(availability));
        }
        log.info("Saved " + saved.size() + " service additional availability row(s)");
        return saved;
    }

    @Override
    public ServiceAdditionalAvailability update(String uuid, ServiceAdditionalAvailability changes) {
        ServiceAdditionalAvailability existing = additionalAvailabilityDao.getByUuid(uuid);
        if (existing == null || Boolean.TRUE.equals(existing.getVoided())) {
            throw new APIException("Service additional availability not found");
        }

        // Validate a copy first, so a refused change never touches the stored row.
        ServiceAdditionalAvailability candidate = new ServiceAdditionalAvailability();
        candidate.setUuid(existing.getUuid());
        candidate.setService(existing.getService());
        candidate.setAvailabilityDate(changes.getAvailabilityDate());
        candidate.setStartTime(changes.getStartTime());
        candidate.setEndTime(changes.getEndTime());
        candidate.setMaxAppointmentsPerSlot(changes.getMaxAppointmentsPerSlot());
        validate(candidate, "", new ArrayList<>());

        existing.setAvailabilityDate(candidate.getAvailabilityDate());
        existing.setStartTime(candidate.getStartTime());
        existing.setEndTime(candidate.getEndTime());
        existing.setMaxAppointmentsPerSlot(candidate.getMaxAppointmentsPerSlot());
        ServiceAdditionalAvailability saved = additionalAvailabilityDao.save(existing);
        log.info("Updated service additional availability: " + uuid);
        return saved;
    }

    private void validate(ServiceAdditionalAvailability availability, String prefix,
                          List<ServiceAdditionalAvailability> earlierInRequest) {
        AppointmentServiceDefinition service = availability.getService();
        if (service == null || Boolean.TRUE.equals(service.getVoided())) {
            throw new APIException(prefix + "service is invalid or voided");
        }
        if (availability.getAvailabilityDate() == null || availability.getStartTime() == null
                || availability.getEndTime() == null) {
            throw new APIException(prefix + "date, startTime and endTime are required");
        }
        if (!availability.getEndTime().after(availability.getStartTime())) {
            throw new APIException(prefix + "endTime must be after startTime");
        }
        int slotMinutes = AppointmentServiceCapacityUtil.resolveDurationMins(service, null);
        long windowMinutes = (availability.getEndTime().getTime() - availability.getStartTime().getTime()) / 60000L;
        if (windowMinutes < slotMinutes) {
            throw new APIException(prefix + "Extra time must be at least " + slotMinutes + " minutes (one slot)");
        }
        if (availability.getMaxAppointmentsPerSlot() != null && availability.getMaxAppointmentsPerSlot() < 1) {
            throw new APIException(prefix + "maxAppointmentsPerSlot must be at least 1");
        }
        if (endDateTime(availability).before(new Date())) {
            throw new APIException(prefix + "Cannot add availability that has already ended");
        }

        List<ServiceAdditionalAvailability> sameDay = new ArrayList<>(
                additionalAvailabilityDao.findForServiceOnDate(service, availability.getAvailabilityDate()));
        for (ServiceAdditionalAvailability earlier : earlierInRequest) {
            if (earlier.getService().equals(service)
                    && toLocalDate(earlier.getAvailabilityDate()).equals(toLocalDate(availability.getAvailabilityDate()))) {
                sameDay.add(earlier);
            }
        }
        for (ServiceAdditionalAvailability existing : sameDay) {
            if (existing.getUuid() != null && existing.getUuid().equals(availability.getUuid())) {
                continue;
            }
            boolean overlaps = existing.getStartTime().before(availability.getEndTime())
                    && existing.getEndTime().after(availability.getStartTime());
            if (overlaps) {
                throw new APIException(prefix + "already has extra time " + hhmm(existing.getStartTime()) + "–"
                        + hhmm(existing.getEndTime()) + " on this date");
            }
        }
    }

    private static String messagePrefix(ServiceAdditionalAvailability availability, int index) {
        AppointmentServiceDefinition service = availability.getService();
        if (service == null || service.getName() == null) {
            return "[" + index + "] ";
        }
        return service.getName() + ": ";
    }

    private static String hhmm(Date time) {
        return new java.text.SimpleDateFormat("HH:mm").format(time);
    }

    private static LocalDate toLocalDate(Date date) {
        if (date instanceof java.sql.Date) {
            return ((java.sql.Date) date).toLocalDate();
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static Date endDateTime(ServiceAdditionalAvailability availability) {
        LocalDateTime dateTime = LocalDateTime.of(toLocalDate(availability.getAvailabilityDate()),
                availability.getEndTime().toLocalTime());
        return Date.from(dateTime.atZone(ZoneId.systemDefault()).toInstant());
    }

    @Override
    public ServiceAdditionalAvailability getByUuid(String uuid) {
        return additionalAvailabilityDao.getByUuid(uuid);
    }

    @Override
    public List<ServiceAdditionalAvailability> search(AppointmentServiceDefinition service, Date fromDate, Date toDate,
                                                      boolean includeVoided) {
        return additionalAvailabilityDao.search(service, fromDate, toDate, includeVoided);
    }

    @Override
    public void voidAdditionalAvailability(ServiceAdditionalAvailability additionalAvailability, String voidReason) {
        additionalAvailability.setVoided(true);
        additionalAvailability.setVoidReason(voidReason);
        additionalAvailability.setVoidedBy(Context.getAuthenticatedUser());
        additionalAvailability.setDateVoided(new Date());
        additionalAvailabilityDao.save(additionalAvailability);
        log.info("Voided service additional availability: " + additionalAvailability.getUuid());
    }
}
