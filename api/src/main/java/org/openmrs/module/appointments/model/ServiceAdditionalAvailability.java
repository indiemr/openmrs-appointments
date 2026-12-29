package org.openmrs.module.appointments.model;

import org.openmrs.BaseOpenmrsData;

import java.io.Serializable;
import java.sql.Time;
import java.util.Date;

public class ServiceAdditionalAvailability extends BaseOpenmrsData implements Serializable {

    private Integer id;

    private AppointmentServiceDefinition service;

    private Date availabilityDate;

    private Time startTime;

    private Time endTime;

    private Integer maxAppointmentsPerSlot;

    public AppointmentServiceDefinition getService() {
        return service;
    }

    public void setService(AppointmentServiceDefinition service) {
        this.service = service;
    }

    public Date getAvailabilityDate() {
        return availabilityDate;
    }

    public void setAvailabilityDate(Date availabilityDate) {
        this.availabilityDate = availabilityDate;
    }

    public Time getStartTime() {
        return startTime;
    }

    public void setStartTime(Time startTime) {
        this.startTime = startTime;
    }

    public Time getEndTime() {
        return endTime;
    }

    public void setEndTime(Time endTime) {
        this.endTime = endTime;
    }

    public Integer getMaxAppointmentsPerSlot() {
        return maxAppointmentsPerSlot;
    }

    public void setMaxAppointmentsPerSlot(Integer maxAppointmentsPerSlot) {
        this.maxAppointmentsPerSlot = maxAppointmentsPerSlot;
    }

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }
}
