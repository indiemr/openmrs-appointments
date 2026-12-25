package org.openmrs.module.appointments.dao.impl;

import org.hibernate.Criteria;
import org.hibernate.Query;
import org.hibernate.SessionFactory;
import org.hibernate.criterion.Restrictions;
import org.openmrs.Patient;
import org.openmrs.User;
import org.openmrs.module.appointments.dao.AppointmentHoldDao;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentHold;
import org.openmrs.module.appointments.model.AppointmentHoldStatus;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.apache.commons.lang.StringUtils;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

public class AppointmentHoldDaoImpl implements AppointmentHoldDao {

    private static final String UNEXPIRED_OVERLAPPING_HOLDS = "from AppointmentHold h "
            + "where h.voided = false "
            + "and h.service.appointmentServiceId = :serviceId "
            + "and h.status = :held "
            + "and h.expiresAt > current_timestamp() "
            + "and h.startDateTime < :slotEnd "
            + "and h.endDateTime > :slotStart";

    private SessionFactory sessionFactory;

    public void setSessionFactory(SessionFactory sessionFactory) {
        this.sessionFactory = sessionFactory;
    }

    @Transactional
    @Override
    public AppointmentHold save(AppointmentHold hold) {
        sessionFactory.getCurrentSession().saveOrUpdate(hold);
        return hold;
    }

    @Override
    public AppointmentHold getByUuid(String uuid) {
        Criteria criteria = sessionFactory.getCurrentSession()
                .createCriteria(AppointmentHold.class);
        criteria.add(Restrictions.eq("uuid", uuid));
        return (AppointmentHold) criteria.uniqueResult();
    }

    @Override
    public void refresh(AppointmentHold hold) {
        sessionFactory.getCurrentSession().refresh(hold);
    }

    @Override
    public int countUnexpiredOverlapping(AppointmentServiceDefinition service,
                                        Date slotStart,
                                        Date slotEnd,
                                        String excludeHoldUuid) {
        String hql = "select count(h) " + UNEXPIRED_OVERLAPPING_HOLDS;
        if (StringUtils.isNotBlank(excludeHoldUuid)) {
            hql += " and h.uuid <> :excludeUuid";
        }
        Query query = sessionFactory.getCurrentSession().createQuery(hql);
        query.setParameter("serviceId", service.getAppointmentServiceId());
        query.setParameter("held", AppointmentHoldStatus.HELD);
        query.setParameter("slotEnd", slotEnd);
        query.setParameter("slotStart", slotStart);
        if (StringUtils.isNotBlank(excludeHoldUuid)) {
            query.setParameter("excludeUuid", excludeHoldUuid);
        }
        Number count = (Number) query.uniqueResult();
        return count != null ? count.intValue() : 0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<Date[]> getUnexpiredOverlappingTimes(AppointmentServiceDefinition service,
                                                     Date rangeStart,
                                                     Date rangeEnd) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "select h.startDateTime, h.endDateTime " + UNEXPIRED_OVERLAPPING_HOLDS);
        query.setParameter("serviceId", service.getAppointmentServiceId());
        query.setParameter("held", AppointmentHoldStatus.HELD);
        query.setParameter("slotEnd", rangeEnd);
        query.setParameter("slotStart", rangeStart);
        List<Object[]> rows = query.list();
        return rows.stream()
                .map(row -> new Date[]{(Date) row[0], (Date) row[1]})
                .collect(Collectors.toList());
    }

    @Override
    public int countActiveForPatient(Patient patient) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "select count(h) from AppointmentHold h "
                        + "where h.voided = false and h.patient = :patient "
                        + "and h.status = :held and h.expiresAt > current_timestamp()");
        query.setParameter("patient", patient);
        query.setParameter("held", AppointmentHoldStatus.HELD);
        Number count = (Number) query.uniqueResult();
        return count != null ? count.intValue() : 0;
    }

    @Override
    public int countUnusedForPatientSince(Patient patient, Date since) {
        // Unused = ended without a booking; HELD rows past expiry count too since no job sweeps them
        Query query = sessionFactory.getCurrentSession().createQuery(
                "select count(h) from AppointmentHold h "
                        + "where h.voided = false and h.patient = :patient and h.dateCreated >= :since "
                        + "and (h.status in (:ended) or (h.status = :held and h.expiresAt <= current_timestamp()))");
        query.setParameter("patient", patient);
        query.setParameter("since", since);
        query.setParameterList("ended", Arrays.asList(AppointmentHoldStatus.EXPIRED, AppointmentHoldStatus.RELEASED));
        query.setParameter("held", AppointmentHoldStatus.HELD);
        Number count = (Number) query.uniqueResult();
        return count != null ? count.intValue() : 0;
    }

    @Override
    public boolean consumeIfActive(String holdUuid, Appointment appointment) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "update AppointmentHold h set h.status = :consumed, h.appointment = :appointment "
                        + "where h.uuid = :uuid and h.status = :held and h.expiresAt > current_timestamp()");
        query.setParameter("consumed", AppointmentHoldStatus.CONSUMED);
        query.setParameter("appointment", appointment);
        query.setParameter("uuid", holdUuid);
        query.setParameter("held", AppointmentHoldStatus.HELD);
        return query.executeUpdate() == 1;
    }

    @Override
    public boolean expireIfDue(String holdUuid) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "update AppointmentHold h set h.status = :expired "
                        + "where h.uuid = :uuid and h.status = :held and h.expiresAt <= current_timestamp()");
        query.setParameter("expired", AppointmentHoldStatus.EXPIRED);
        query.setParameter("uuid", holdUuid);
        query.setParameter("held", AppointmentHoldStatus.HELD);
        return query.executeUpdate() == 1;
    }

    @Override
    public boolean releaseIfHeld(String holdUuid, User releasedBy, Date releasedAt) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "update AppointmentHold h set h.status = :released, h.changedBy = :changedBy, h.dateChanged = :dateChanged "
                        + "where h.uuid = :uuid and h.status = :held");
        query.setParameter("released", AppointmentHoldStatus.RELEASED);
        query.setParameter("changedBy", releasedBy);
        query.setParameter("dateChanged", releasedAt);
        query.setParameter("uuid", holdUuid);
        query.setParameter("held", AppointmentHoldStatus.HELD);
        return query.executeUpdate() == 1;
    }

    @Override
    public boolean extendIfActive(AppointmentHold hold, Date newExpiresAt, User extendedBy, Date extendedAt) {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "update AppointmentHold h set h.expiresAt = :newExpiresAt, h.changedBy = :changedBy, h.dateChanged = :dateChanged "
                        + "where h.uuid = :uuid and h.status = :held and h.expiresAt > current_timestamp() "
                        + "and h.expiresAt < :newExpiresAt");
        query.setParameter("newExpiresAt", newExpiresAt);
        query.setParameter("changedBy", extendedBy);
        query.setParameter("dateChanged", extendedAt);
        query.setParameter("uuid", hold.getUuid());
        query.setParameter("held", AppointmentHoldStatus.HELD);
        boolean extended = query.executeUpdate() == 1;
        if (extended) {
            // Bulk update bypasses the session; reload so the caller sees the new expiry
            sessionFactory.getCurrentSession().refresh(hold);
        }
        return extended;
    }

    @Override
    public int expireAllDue() {
        Query query = sessionFactory.getCurrentSession().createQuery(
                "update AppointmentHold h set h.status = :expired "
                        + "where h.status = :held and h.expiresAt <= current_timestamp()");
        query.setParameter("expired", AppointmentHoldStatus.EXPIRED);
        query.setParameter("held", AppointmentHoldStatus.HELD);
        return query.executeUpdate();
    }

    @Override
    public boolean acquireSlotLock(String lockKey, int timeoutSeconds) {
        Number result = (Number) sessionFactory.getCurrentSession()
                .createSQLQuery("SELECT GET_LOCK(:lockKey, :timeout)")
                .setParameter("lockKey", lockKey)
                .setParameter("timeout", timeoutSeconds)
                .uniqueResult();
        return result != null && result.intValue() == 1;
    }

    @Override
    public void releaseSlotLock(String lockKey) {
        sessionFactory.getCurrentSession()
                .createSQLQuery("SELECT RELEASE_LOCK(:lockKey)")
                .setParameter("lockKey", lockKey)
                .uniqueResult();
    }
}