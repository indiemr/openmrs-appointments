package org.openmrs.module.appointments.dao.impl;

import org.hibernate.Criteria;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.criterion.Restrictions;
import org.openmrs.module.appointments.dao.ServiceAdditionalAvailabilityDao;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.springframework.transaction.annotation.Transactional;

import javax.persistence.criteria.CriteriaBuilder;
import javax.persistence.criteria.CriteriaQuery;
import javax.persistence.criteria.Predicate;
import javax.persistence.criteria.Root;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class ServiceAdditionalAvailabilityDaoImpl implements ServiceAdditionalAvailabilityDao {

    private SessionFactory sessionFactory;

    public void setSessionFactory(SessionFactory sessionFactory) {
        this.sessionFactory = sessionFactory;
    }

    @Transactional
    @Override
    public ServiceAdditionalAvailability save(ServiceAdditionalAvailability additionalAvailability) {
        sessionFactory.getCurrentSession().saveOrUpdate(additionalAvailability);
        return additionalAvailability;
    }

    @Override
    public ServiceAdditionalAvailability getByUuid(String uuid) {
        Session currentSession = sessionFactory.getCurrentSession();
        Criteria criteria = currentSession.createCriteria(ServiceAdditionalAvailability.class);
        criteria.add(Restrictions.eq("uuid", uuid));
        return (ServiceAdditionalAvailability) criteria.uniqueResult();
    }

    @Override
    public List<ServiceAdditionalAvailability> search(AppointmentServiceDefinition service, Date fromDate, Date toDate,
                                                      boolean includeVoided) {
        CriteriaBuilder cb = sessionFactory.getCurrentSession().getCriteriaBuilder();
        CriteriaQuery<ServiceAdditionalAvailability> query = cb.createQuery(ServiceAdditionalAvailability.class);
        Root<ServiceAdditionalAvailability> root = query.from(ServiceAdditionalAvailability.class);

        List<Predicate> predicates = new ArrayList<>();
        if (service != null) {
            predicates.add(cb.equal(root.get("service").get("appointmentServiceId"), service.getAppointmentServiceId()));
        }
        if (fromDate != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("availabilityDate"), toSqlDate(fromDate)));
        }
        if (toDate != null) {
            predicates.add(cb.lessThanOrEqualTo(root.get("availabilityDate"), toSqlDate(toDate)));
        }
        if (!includeVoided) {
            predicates.add(cb.equal(root.get("voided"), false));
        }
        if (!predicates.isEmpty()) {
            query.where(cb.and(predicates.toArray(new Predicate[0])));
        }
        query.orderBy(cb.asc(root.get("availabilityDate")), cb.asc(root.get("startTime")));
        return sessionFactory.getCurrentSession().createQuery(query).getResultList();
    }

    @Override
    public List<ServiceAdditionalAvailability> findForServiceOnDate(AppointmentServiceDefinition service, Date date) {
        if (service == null || date == null) {
            return Collections.emptyList();
        }
        return search(service, date, date, false);
    }

    private static java.sql.Date toSqlDate(Date date) {
        if (date instanceof java.sql.Date) {
            return (java.sql.Date) date;
        }
        return java.sql.Date.valueOf(date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate());
    }
}
