package org.openmrs.module.appointments.web.mapper;

import org.openmrs.module.Module;
import org.openmrs.module.ModuleFactory;
import org.openmrs.module.billing.api.IBillService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Payment;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Concept;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.Provider;
import org.openmrs.api.APIException;
import org.openmrs.api.ConceptService;
import org.openmrs.api.LocationService;
import org.openmrs.api.PatientService;
import org.openmrs.api.ProviderService;
import org.openmrs.api.context.Context;
import org.openmrs.module.indiemrcore.resourcesource.api.IndiemrResourceSourceService;
import org.openmrs.module.indiemrcore.resourcesource.model.IndiemrResourceSource;
import org.openmrs.module.indiemrcore.resourcesource.model.ResourceSource;
import org.openmrs.module.indiemrcore.resourcesource.model.ResourceType;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.model.AppointmentKind;
import org.openmrs.module.appointments.model.AppointmentNote;
import org.openmrs.module.appointments.model.AppointmentReason;
import org.openmrs.module.appointments.model.AppointmentPriority;
import org.openmrs.module.appointments.model.AppointmentProvider;
import org.openmrs.module.appointments.model.AppointmentProviderResponse;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.AppointmentServiceType;
import org.openmrs.module.appointments.model.AppointmentStatus;
import org.openmrs.module.appointments.service.AppointmentNoteService;
import org.openmrs.module.appointments.service.AppointmentServiceDefinitionService;
import org.openmrs.module.appointments.service.AppointmentsService;
import org.openmrs.module.appointments.util.AppointmentDateOnlyUtil;
import org.openmrs.module.appointments.web.contract.AppointmentBillSummary;
import org.openmrs.module.appointments.web.contract.AppointmentDefaultResponse;
import org.openmrs.module.appointments.web.contract.AppointmentNoteResponse;
import org.openmrs.module.appointments.web.contract.AppointmentPaymentSummary;
import org.openmrs.module.appointments.web.contract.AppointmentProviderDetail;
import org.openmrs.module.appointments.web.contract.AppointmentQuery;
import org.openmrs.module.appointments.web.contract.AppointmentReasonResponse;
import org.openmrs.module.appointments.web.contract.AppointmentRequest;
import org.openmrs.module.appointments.web.extension.AppointmentResponseExtension;
import org.openmrs.module.webservices.rest.web.response.ConversionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AppointmentMapper {
    static final String REFUND_PAYMENT_MODE_GP = "appointments.refundPaymentModeUuid";
    static final String DEFAULT_REFUND_PAYMENT_MODE_UUID = "c2b28408-ba87-46cc-b0de-920293dca09f";
    @Autowired
    LocationService locationService;

    @Autowired
    ProviderService providerService;

    @Autowired
    PatientService patientService;

    @Autowired
    AppointmentServiceDefinitionService appointmentServiceDefinitionService;

    @Autowired
    AppointmentServiceMapper appointmentServiceMapper;

    @Autowired
    AppointmentsService appointmentsService;

    @Autowired
    ConceptService conceptService;

    @Autowired
    AppointmentNoteService appointmentNoteService;

    @Autowired
    AppointmentNoteMapper appointmentNoteMapper;

    @Autowired(required = false)
    AppointmentResponseExtension appointmentResponseExtension;

    private Log log = LogFactory.getLog(this.getClass());

    public List<AppointmentDefaultResponse> constructResponse(List<Appointment> appointments) {
        // One batched query for the whole page instead of one per appointment
        Map<String, List<AppointmentNoteResponse>> notesByAppointment = new LinkedHashMap<>();
        Map<String, IndiemrResourceSource> sourceByAppointment = new HashMap<>();
        if (!appointments.isEmpty()) {
            for (AppointmentNote note : appointmentNoteService.getNotes(appointments)) {
                notesByAppointment.computeIfAbsent(note.getAppointment().getUuid(), k -> new ArrayList<>())
                        .add(appointmentNoteMapper.constructResponse(note));
            }
            sourceByAppointment = resourceSourceService().getAll(ResourceType.APPOINTMENT,
                    appointments.stream().map(Appointment::getUuid).collect(Collectors.toList()));
        }
        Map<String, IndiemrResourceSource> sources = sourceByAppointment;
        return appointments.stream().map(as -> {
            AppointmentDefaultResponse response = this.mapToDefaultResponse(as, new AppointmentDefaultResponse());
            response.setNotes(notesByAppointment.getOrDefault(as.getUuid(), new ArrayList<>()));
            setSource(response, sources.get(as.getUuid()));
            return response;
        }).collect(Collectors.toList());
    }

    public AppointmentDefaultResponse constructResponse(Appointment appointment) {
        AppointmentDefaultResponse response = this.mapToDefaultResponse(appointment, new AppointmentDefaultResponse());
        response.setNotes(appointmentNoteMapper.constructResponse(appointmentNoteService.getNotes(appointment, null)));
        setSource(response, resourceSourceService().get(ResourceType.APPOINTMENT, appointment.getUuid()));
        return response;
    }

    /** No recorded source means the appointment was created at the clinic. */
    private void setSource(AppointmentDefaultResponse response, IndiemrResourceSource source) {
        response.setSource(source != null ? source.getSource().name() : ResourceSource.CLINIC.name());
        response.setSourcePartner(source != null ? source.getSourcePartner() : null);
        response.setExternalRef(source != null ? source.getExternalRef() : null);
    }

    private IndiemrResourceSourceService resourceSourceService() {
        return Context.getService(IndiemrResourceSourceService.class);
    }

    public Appointment fromRequest(AppointmentRequest appointmentRequest) {
        Appointment appointment;
        if (!StringUtils.isBlank(appointmentRequest.getUuid())) {
            appointment = appointmentsService.getAppointmentByUuid(appointmentRequest.getUuid());
            if (appointment == null) {
                // An unknown uuid returns null here. Fail with a clear message rather than letting the
                // mapping below NPE.
                throw new APIException("No appointment found with uuid: " + appointmentRequest.getUuid());
            }
        } else {
            appointment = new Appointment();
            appointment.setPatient(patientService.getPatientByUuid(appointmentRequest.getPatientUuid()));
            if (!StringUtils.isEmpty(appointmentRequest.getAppointmentNumber())) {
                appointment.setAppointmentNumber(appointmentRequest.getAppointmentNumber());
            }
        }
        mapAppointmentRequestToAppointment(appointmentRequest, appointment);
        return appointment;
    }

    public Appointment fromRequestClonedAppointment(AppointmentRequest appointmentRequest) {
        Appointment appointment = new Appointment();
        appointment.setUuid(appointmentRequest.getUuid());
        appointment.setPatient(patientService.getPatientByUuid(appointmentRequest.getPatientUuid()));
        mapAppointmentRequestToAppointment(appointmentRequest, appointment);
        return appointment;
    }

    /**
     * null keeps the current override; blank clears it; a uuid sets it.
     * When the service changes and no override is sent, the old override is dropped so the
     * new service's default billable service applies.
     */
    private void applyBillableServiceOverride(AppointmentRequest appointmentRequest, Appointment appointment,
                                              AppointmentServiceDefinition previousService,
                                              String previousEffectiveBillableServiceUuid) {
        String requested = appointmentRequest.getBillableServiceUuid();
        if (requested != null) {
            appointment.setBillableServiceUuid(StringUtils.isBlank(requested) ? null : requested.trim());
        } else {
            boolean serviceChanged = previousService != null && appointment.getService() != null
                    && !StringUtils.equals(previousService.getUuid(), appointment.getService().getUuid());
            if (serviceChanged) {
                appointment.setBillableServiceUuid(null);
            }
        }
        // Existing appointment only: flag a bill sync when what it is billed with actually changed.
        // The mapper runs twice per save (AppointmentEventsAdvice.before calls the Supplier), and only the first run
        // sees the stored appointment, so decide once and keep that decision.
        if (previousService != null && appointment.getBillableServiceChanged() == null) {
            appointment.setBillableServiceChanged(!StringUtils.equals(previousEffectiveBillableServiceUuid,
                    appointment.resolveEffectiveBillableServiceUuid()));
        }
    }

    public void mapAppointmentRequestToAppointment(AppointmentRequest appointmentRequest, Appointment appointment) {
        AppointmentServiceDefinition appointmentServiceDefinition = appointmentServiceDefinitionService.getAppointmentServiceByUuid(appointmentRequest.getServiceUuid());
        AppointmentServiceType appointmentServiceType = null;
        if (appointmentRequest.getServiceTypeUuid() != null) {
            if (appointmentServiceDefinition == null) {
                // Null whenever the service uuid is unknown. Without this guard the dereference below
                // throws NPE -- 500 on /appointments/conflicts, and a stack-trace 400 on save, because
                // an NPE is not an APIException and skips the WARN branch entirely.
                throw new APIException("Invalid service or service not found");
            }
            appointmentServiceType = getServiceTypeByUuid(appointmentServiceDefinition.getServiceTypes(true), appointmentRequest.getServiceTypeUuid());
        }
        if (StringUtils.isNotBlank(appointmentRequest.getStatus())){
            appointment.setStatus(AppointmentStatus.valueOf(appointmentRequest.getStatus()));
        }

        if (appointmentRequest.getDateAppointmentScheduled() != null) {
            appointment.setDateAppointmentScheduled(appointmentRequest.getDateAppointmentScheduled());
        } else if (appointment.getDateAppointmentScheduled() == null) {
            // Only stamp on create. This method is also the edit path, and edit payloads omit the
            // field, so stamping unconditionally overwrote the original booking date on every edit.
            appointment.setDateAppointmentScheduled(new Date());
        }
        AppointmentServiceDefinition previousService = appointment.getService();
        String previousEffectiveBillableServiceUuid = appointment.resolveEffectiveBillableServiceUuid();
        appointment.setServiceType(appointmentServiceType);
        appointment.setService(appointmentServiceDefinition);
        applyBillableServiceOverride(appointmentRequest, appointment, previousService,
                previousEffectiveBillableServiceUuid);
        //appointment.setProvider(identifyAppointmentProvider(appointmentRequest.getProviderUuid()));
        if (StringUtils.isNotBlank(appointmentRequest.getLocationUuid()) || appointment.getLocation() == null) {
            // Retain the stored location when an edit omits it. Blanking it silently kills the
            // row's billing, calendar and SMS side effects, all of which re-resolve the appointment
            // after save.
            Location location = identifyAppointmentLocation(appointmentRequest.getLocationUuid());
            if (location == null && StringUtils.isNotBlank(appointmentRequest.getLocationUuid())) {
                // An unknown location uuid returns null; assigning it would persist a row with no
                // location instead of rejecting a bad request.
                throw new APIException("Invalid location or location not found");
            }
            appointment.setLocation(location);
        }

        appointment.setAppointmentKind(AppointmentKind.valueOf(appointmentRequest.getAppointmentKind()));
        appointment.setComments(appointmentRequest.getComments());
        appointment.setSendSms(appointmentRequest.getSendSms());
        appointment.setCreateBill(appointmentRequest.getCreateBill());
        appointment.setPayments(appointmentRequest.getPayments());
        if (appointmentRequest.getPriority() != null || StringUtils.isNotBlank(appointmentRequest.getPriority())) {
                appointment.setPriority(AppointmentPriority.valueOf(appointmentRequest.getPriority()));
        }

        if(Boolean.TRUE.equals(appointmentRequest.getDateOnly())) {
            try {
                Date parsedDate = AppointmentDateOnlyUtil.parseAppointmentDate(appointmentRequest.getAppointmentDate());
                if (parsedDate == null) {
                    throw new ConversionException("appointmentDate is required when dateOnly is true");
                }
                appointment.setDateOnly(true);
                appointment.setAppointmentDate(parsedDate);
                appointment.setStartDateTime(null);
                appointment.setEndDateTime(null);
            } catch (Exception e) {
                throw new ConversionException("appointmentDate must be in yyyy-MM-dd format");
            }
        } else {
            appointment.setDateOnly(false);
            appointment.setAppointmentDate(null);
            appointment.setStartDateTime(appointmentRequest.getStartDateTime());
            appointment.setEndDateTime(appointmentRequest.getEndDateTime());
        }

        mapProvidersForAppointment(appointment, appointmentRequest.getProviders());
        mapReasonsForAppointment(appointment, appointmentRequest.getReasonConceptUuids());
    }

    private Provider identifyAppointmentProvider(String providerUuid) {
        return providerService.getProviderByUuid(providerUuid);
    }

    private Location identifyAppointmentLocation(String locationUuid) {
        return locationService.getLocationByUuid(locationUuid);
    }

    private void mapProvidersForAppointment(Appointment appointment, List<AppointmentProviderDetail> newProviders) {
        Set<AppointmentProvider> existingProviders = appointment.getProviders();

        if (existingProviders != null) {
            for (AppointmentProvider appointmentProvider : existingProviders) {
                boolean exists = newProviders != null && newProviders.stream().anyMatch(p -> p.getUuid().equals(appointmentProvider.getProvider().getUuid()));
                if (!exists) {
                    appointmentProvider.setResponse(AppointmentProviderResponse.CANCELLED);
                    appointmentProvider.setVoided(true);
                    appointmentProvider.setVoidReason(AppointmentProviderResponse.CANCELLED.toString());
                }
            }
        }

        if (newProviders != null && !newProviders.isEmpty()) {
            if (appointment.getProviders() == null) {
                appointment.setProviders(new HashSet<>());
            }
            for (AppointmentProviderDetail providerDetail : newProviders) {
                List<AppointmentProvider> providers = appointment.getProviders().stream().filter(p -> p.getProvider().getUuid().equals(providerDetail.getUuid())).collect(Collectors.toList());
                if (providers.isEmpty()) {
                    AppointmentProvider newAppointmentProvider = createNewAppointmentProvider(providerDetail);
                    newAppointmentProvider.setAppointment(appointment);
                    appointment.getProviders().add(newAppointmentProvider);
                } else {
                    providers.forEach(existingAppointmentProvider -> {
                        //TODO: if currentUser is same person as provider, set ACCEPTED
                        existingAppointmentProvider.setResponse(mapProviderResponse(providerDetail.getResponse()));
                        existingAppointmentProvider.setVoided(Boolean.FALSE);
                        existingAppointmentProvider.setVoidReason(null);
                    });
                }
            }
        }

    }

    private void mapReasonsForAppointment(Appointment appointment, List<String> reasonConceptUuids) {
        if (reasonConceptUuids == null || reasonConceptUuids.isEmpty()) {
            return;
        }

        if (appointment.getReasons() == null) {
            appointment.setReasons(new HashSet<>());
        }

        Set<AppointmentReason> existingReasons = appointment.getReasons();
        Set<AppointmentReason> newReasons = new HashSet<>();

        for (String conceptUuid : reasonConceptUuids) {
            Concept concept = conceptService.getConceptByUuid(conceptUuid);
            if (concept == null) {
                throw new ConversionException("Bad Request. No concept found with UUID: " + conceptUuid);
            }
            if (concept.getRetired()) {
                throw new ConversionException("Bad Request. Concept with UUID: " + conceptUuid + " is retired");
            }

            boolean exists = existingReasons.stream()
                    .anyMatch(r -> r.getConcept() != null && r.getConcept().getUuid().equals(conceptUuid));

            if (!exists) {
                AppointmentReason reason = new AppointmentReason();
                reason.setConcept(concept);
                reason.setAppointment(appointment);
                newReasons.add(reason);
            }
        }

        for (AppointmentReason existingReason : existingReasons) {
            if (existingReason.getConcept() != null) {
                boolean stillExists = reasonConceptUuids.stream()
                        .anyMatch(uuid -> uuid.equals(existingReason.getConcept().getUuid()));
                if (!stillExists) {
                    existingReason.setVoided(true);
                    existingReason.setVoidReason("Removed from appointment");
                }
            }
        }

        appointment.getReasons().addAll(newReasons);
    }

    private AppointmentProvider createNewAppointmentProvider(AppointmentProviderDetail providerDetail) {
        Provider provider = identifyAppointmentProvider(providerDetail.getUuid());
        if (provider == null) {
            throw new ConversionException("Bad Request. No such provider.");
        }
        AppointmentProvider appointmentProvider = new AppointmentProvider();
        appointmentProvider.setProvider(provider);
        appointmentProvider.setResponse(mapProviderResponse(providerDetail.getResponse()));
        appointmentProvider.setComments(providerDetail.getComments());
        return appointmentProvider;
    }

    public AppointmentProviderResponse mapProviderResponse(String response) {
        String namedEnum = StringUtils.isEmpty(response) ? AppointmentProviderResponse.ACCEPTED.toString() : response.toUpperCase();
        //TODO: validation if not valid enum string
        return AppointmentProviderResponse.valueOf(namedEnum);
    }


    private AppointmentServiceType getServiceTypeByUuid(Set<AppointmentServiceType> serviceTypes, String serviceTypeUuid) {
        return serviceTypes.stream()
                .filter(avb -> avb.getUuid().equals(serviceTypeUuid)).findAny().get();
    }

    public Appointment mapQueryToAppointment(AppointmentQuery searchQuery) {
        Appointment appointment = new Appointment();
        appointment.setService(
                appointmentServiceDefinitionService.getAppointmentServiceByUuid(searchQuery.getServiceUuid()));
        appointment.setPatient(patientService.getPatientByUuid(searchQuery.getPatientUuid()));
        appointment.setProvider(identifyAppointmentProvider(searchQuery.getProviderUuid()));
        appointment.setLocation(identifyAppointmentLocation(searchQuery.getLocationUuid()));
        if (searchQuery.getStatus() != null) {
            appointment.setStatus(AppointmentStatus.valueOf(searchQuery.getStatus()));
        }
        return appointment;
    }

    private AppointmentDefaultResponse mapToDefaultResponse(Appointment a, AppointmentDefaultResponse response) {
        response.setUuid(a.getUuid());
        response.setAppointmentNumber(a.getAppointmentNumber());
        response.setDateCreated(a.getDateCreated());
        response.setDateAppointmentScheduled(a.getDateAppointmentScheduled());
        response.setPatient(createPatientMap(a.getPatient()));
        response.setService(appointmentServiceMapper.constructDefaultResponse(a.getService()));
        response.setServiceType(createServiceTypeMap(a.getServiceType()));
        //response.setProvider(createProviderMap(a.getProvider()));
        response.setLocation(createLocationMap(a.getLocation()));
        
        response.setAppointmentKind(a.getAppointmentKind().name());
        response.setStatus(a.getStatus().name());
        response.setComments(a.getComments());
        response.setPriority(a.getPriority() != null ? a.getPriority().name() : null);
        if (appointmentResponseExtension != null)
            response.setAdditionalInfo(appointmentResponseExtension.run(a));
        response.setProviders(mapAppointmentProviders(a.getProviders()));
        response.setReasons(mapAppointmentReasons(a.getReasons()));
        response.setRecurring(a.isRecurring());
        response.setVoided(a.getVoided());
        response.setDateOnly(a.isDateOnlyAppointment());
        response.setAppointmentDate(AppointmentDateOnlyUtil.formatAppointmentDate(a.getAppointmentDate()));

        if (a.isDateOnlyAppointment()) {
            response.setStartDateTime(null);
            response.setEndDateTime(null);
        } else {
            response.setStartDateTime(a.getStartDateTime());
            response.setEndDateTime(a.getEndDateTime());
        }
        response.setBillableServiceUuid(a.getBillableServiceUuid());
        if (StringUtils.isNotBlank(a.getBillUuid())) {
            AppointmentBillSummary billSummary = resolveAppointmentBillSummary(a.getBillUuid());
            if (billSummary != null) {
                response.setBill(billSummary);
            }
        }
        
        HashMap extensions = new HashMap();
        extensions.put("patientEmailDefined", isPatientEmailDefined(a));
        response.setExtensions(extensions);
        response.setTeleconsultationLink(a.getTeleHealthVideoLink());
        if (a.getNotificationResults() != null) {
            List<HashMap<String, String>> collect = a.getNotificationResults().stream().map(nr -> {
                HashMap<String, String> notificationResult = new HashMap<>();
                notificationResult.put("medium", nr.getMedium());
                notificationResult.put("status", String.valueOf(nr.getStatus()));
                return notificationResult;
            }).collect(Collectors.toList());
            if (!collect.isEmpty()) {
                response.getExtensions().put("notificationResults", collect);
            }
        }
        return response;
    }

    private Boolean isPatientEmailDefined(Appointment a) {
        return a.hasPatientAttribute("email");
    }

    private List<AppointmentProviderDetail> mapAppointmentProviders(Set<AppointmentProvider> providers) {
        List<AppointmentProviderDetail> providerList = new ArrayList<>();
        if (providers != null) {
            for (AppointmentProvider apptProviderAssociation : providers) {
                AppointmentProviderDetail providerDetail = new AppointmentProviderDetail();
                providerDetail.setUuid(apptProviderAssociation.getProvider().getUuid());
                providerDetail.setComments(apptProviderAssociation.getComments());
                providerDetail.setResponse(apptProviderAssociation.getResponse().toString());
                providerDetail.setName(apptProviderAssociation.getProvider().getName());
                providerList.add(providerDetail);
            }
        }
        return providerList;
    }

    private AppointmentBillSummary resolveAppointmentBillSummary(String billUuid) {
        // if (!isBillingModuleStarted()) {
        //     return null;
        // }
        try {
            Bill bill = Context.getService(IBillService.class).getByUuid(billUuid);
            if (bill == null) {
                return null;
            }
            AppointmentBillSummary summary = new AppointmentBillSummary();
            summary.setUuid(bill.getUuid());
            summary.setAmount(bill.getTotal());
            BigDecimal paidAmount = resolveNetPaidAmount(bill);
            summary.setPaidAmount(paidAmount);
            summary.setStatus(resolveNetBillStatus(bill, paidAmount));
            summary.setPayments(mapBillPayments(bill));
            if (bill.getLineItems() != null && !bill.getLineItems().isEmpty()
                    && bill.getLineItems().get(0).getBillableService() != null) {
                summary.setDisplay(bill.getLineItems().get(0).getBillableService().getName());
            }
            return summary;
        } catch (Exception e) {
            log.warn("Could not resolve bill for appointment", e);
            return null;
        }
    }

    private List<AppointmentPaymentSummary> mapBillPayments(Bill bill) {
        List<AppointmentPaymentSummary> result = new ArrayList<>();
        if (bill.getPayments() == null) {
            return result;
        }
        for (Payment payment : bill.getPayments()) {
            if (payment == null || Boolean.TRUE.equals(payment.getVoided())) {
                continue;
            }
            AppointmentPaymentSummary item = new AppointmentPaymentSummary();
            item.setUuid(payment.getUuid());
            item.setAmount(payment.getAmount());
            item.setAmountTendered(payment.getAmountTendered());
            if (payment.getInstanceType() != null) {
                item.setPaymentMode(payment.getInstanceType().getUuid());
                item.setDisplay(payment.getInstanceType().getName());
            }
            result.add(item);
        }
        return result;
    }

    private BigDecimal resolveNetPaidAmount(Bill bill) {
        BigDecimal net = BigDecimal.ZERO;
        if (bill.getPayments() == null) {
            return net;
        }
        for (Payment payment : bill.getPayments()) {
            if (payment == null || Boolean.TRUE.equals(payment.getVoided())) {
                continue;
            }
            BigDecimal tendered = payment.getAmountTendered() != null
                    ? payment.getAmountTendered()
                    : payment.getAmount();
            if (tendered == null) {
                continue;
            }
            net = isRefundPayment(payment) ? net.subtract(tendered) : net.add(tendered);
        }
        return net.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : net;
    }

    private String resolveNetBillStatus(Bill bill, BigDecimal paidAmount) {
        BillStatus stored = bill.getStatus();
        if (stored == BillStatus.CANCELLED || stored == BillStatus.ADJUSTED || stored == BillStatus.EXEMPTED) {
            return stored.name();
        }
        BigDecimal total = bill.getTotal() != null ? bill.getTotal() : BigDecimal.ZERO;
        BigDecimal paid = paidAmount != null ? paidAmount : BigDecimal.ZERO;
        if (paid.compareTo(BigDecimal.ZERO) <= 0) {
            return BillStatus.PENDING.name();
        }
        if (paid.compareTo(total) >= 0) {
            return BillStatus.PAID.name();
        }
        return BillStatus.POSTED.name();
    }

    private boolean isRefundPayment(Payment payment) {
        if (payment.getInstanceType() == null || StringUtils.isBlank(payment.getInstanceType().getUuid())) {
            return false;
        }
        String paymentModeUuid = payment.getInstanceType().getUuid();
        if (StringUtils.equals(DEFAULT_REFUND_PAYMENT_MODE_UUID, paymentModeUuid)) {
            return true;
        }
        try {
            String refundModeUuid = Context.getAdministrationService()
                    .getGlobalProperty(REFUND_PAYMENT_MODE_GP);
            return StringUtils.isNotBlank(refundModeUuid)
                    && StringUtils.equals(refundModeUuid, paymentModeUuid);
        } catch (Exception e) {
            return false;
        }
    }
    
    private boolean isBillingModuleStarted() {
        Module billingModule = ModuleFactory.getModuleById("billing");
        return billingModule != null && billingModule.isStarted();
    }

    private List<AppointmentReasonResponse> mapAppointmentReasons(Set<AppointmentReason> reasons) {
        List<AppointmentReasonResponse> reasonsList = new ArrayList<>();
        if (reasons == null || reasons.isEmpty()) {
            return reasonsList;
        }

        for (AppointmentReason appointmentReason : reasons) {
            if (appointmentReason.getVoided() || appointmentReason.getConcept() == null) {
                continue;
            }

            Concept concept = appointmentReason.getConcept();
            String conceptName = "";
            if (concept.getName() != null) {
                conceptName = concept.getName().getName();
            } else if (concept.getFullySpecifiedName(Context.getLocale()) != null) {
                conceptName = concept.getFullySpecifiedName(Context.getLocale()).getName();
            }
            AppointmentReasonResponse response = new AppointmentReasonResponse(
                    concept.getUuid(),
                    conceptName
            );
            reasonsList.add(response);
        }

        return reasonsList;
    }

    private Map createServiceTypeMap(AppointmentServiceType s) {
        Map serviceTypeMap = null;
        if (s != null) {
            serviceTypeMap = new HashMap();
            serviceTypeMap.put("name", s.getName());
            serviceTypeMap.put("uuid", s.getUuid());
            serviceTypeMap.put("duration", s.getDuration());
        }
        return serviceTypeMap;
    }

    private Map createLocationMap(Location l) {
        Map locationMap = null;
        if (l != null) {
            locationMap = new HashMap();
            locationMap.put("name", l.getName());
            locationMap.put("uuid", l.getUuid());
        }
        return locationMap;
    }

    private Map createPatientMap(Patient p) {
        Map map = new HashMap();
        Map<String, String> customAttributesMap = mapAttributeTypes(p);
        map.put("name", p.getPersonName().getFullName());
        map.put("uuid", p.getUuid());
        map.put("identifier", p.getPatientIdentifier().getIdentifier());
        map.put("age", p.getAge());
        map.put("gender", p.getGender());
        map.put("birthDate", p.getBirthdate());
        map.put("customAttributes", customAttributesMap);
        map.putAll(p.getActiveIdentifiers().stream().filter(e -> e.getIdentifierType() != null).collect(Collectors.toMap(e -> e.getIdentifierType().toString().replaceAll("[- ]", ""), e -> e.getIdentifier(), (e1, e2) -> e1 + "," + e2)));
        return map;
    }

    private static Map<String, String> mapAttributeTypes(Patient p) {
        String customPersonAttributeTypes = Context.getAdministrationService().getGlobalProperty("appointments.customPersonAttributeTypes");
        String[] attributeTypes = customPersonAttributeTypes != null ? customPersonAttributeTypes.split(",") : new String[0];
        Map<String, String> customAttributesMap = new HashMap<>();
        for (String attributeType : attributeTypes) {
            if (p.getAttribute(attributeType) != null) {
                customAttributesMap.put(attributeType, p.getAttribute(attributeType).toString());
            }
        }
        return customAttributesMap;
    }

    public AppointmentProvider mapAppointmentProvider(AppointmentProviderDetail providerDetail) {
        AppointmentProvider appointmentProvider = new AppointmentProvider();
        appointmentProvider.setProvider(identifyAppointmentProvider(providerDetail.getUuid()));
        appointmentProvider.setResponse(mapProviderResponse(providerDetail.getResponse()));
        appointmentProvider.setComments(providerDetail.getComments());
        return appointmentProvider;
    }

    public Map<String, List<AppointmentDefaultResponse>> constructConflictResponse(Map<Enum, List<Appointment>> conflicts) {
        Map<String, List<AppointmentDefaultResponse>> conflictsResponse = new HashMap<>();
        for (Map.Entry<Enum, List<Appointment>> entry : conflicts.entrySet()) {
            conflictsResponse.put(entry.getKey().name(), constructResponse(entry.getValue()));
        }
        return conflictsResponse;
    }
}
