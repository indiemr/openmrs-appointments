package org.openmrs.module.appointments.dao;

import java.util.Date;

import org.openmrs.Provider;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentSearchRequestModel;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentServiceType;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.openmrs.module.appointments.model.AppointmentSearchRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface AppointmentDao {
    List<Appointment> getAllAppointments(Date forDate);
    List<Appointment> getAllAppointmentsReminder(String afterTime);

    @Transactional
    void save(Appointment appointment);

    List<Appointment> search(Appointment appointment);

    List<Appointment> search(AppointmentSearchRequestModel searchQuery);

    List<Appointment> getAllFutureAppointmentsForService(AppointmentServiceDefinition appointmentServiceDefinition);

    List<Appointment> getAllFutureAppointmentsForServiceType(AppointmentServiceType appointmentServiceType);

    List<Appointment> getAppointmentsForService(AppointmentServiceDefinition appointmentServiceDefinition, Date startDate, Date endDate, List<AppointmentStatus> appointmentStatusFilterList);

	Appointment getAppointmentByUuid(String uuid);

    List<Appointment> getAllAppointmentsInDateRange(Date startDate, Date endDate);

    List<Appointment> search(AppointmentSearchRequest appointmentSearchRequest);

    List<Appointment> getAppointmentsForPatient(Integer patientId);

    List<Appointment> getAppointmentsWithoutDates(AppointmentSearchRequestModel searchQuery, Integer limit);

    List<Appointment> getAppointmentsByUuids(List<String> uuids);

    int countOverlappingAppointmentsForService(AppointmentServiceDefinition service,
        Provider provider,
        Date slotStart,
        Date slotEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses);

    int countOverlappingAppointmentsForProvider(Provider provider,
        Date slotStart,
        Date slotEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses);

    /**
     * Start and end times ({start, end}) of the appointments that countOverlappingAppointmentsForService would count
     * for the given range, one entry per appointment.
     */
    List<Date[]> getOverlappingAppointmentTimesForService(AppointmentServiceDefinition service,
        Date rangeStart,
        Date rangeEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses);

    /**
     * Start and end times ({start, end}) of the appointments that countOverlappingAppointmentsForProvider would count
     * for the given range, one entry per appointment.
     */
    List<Date[]> getOverlappingAppointmentTimesForProvider(Provider provider,
        Date rangeStart,
        Date rangeEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses);

    int countOverlappingAppointmentsForPatient(
        String patientUuid,
        Date slotStart,
        Date slotEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses);

    List<Appointment> getOverlappingAppointmentsForPatient(
        String patientUuid,
        Date rangeStart,
        Date rangeEnd,
        String excludeAppointmentUuid,
        List<AppointmentStatus> statuses
    );
}
