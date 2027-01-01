package org.openmrs.module.appointments.web.controller;

import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.APIException;
import org.openmrs.module.appointments.model.AppointmentServiceDefinition;
import org.openmrs.module.appointments.model.ServiceAdditionalAvailability;
import org.openmrs.module.appointments.service.AppointmentServiceDefinitionService;
import org.openmrs.module.appointments.service.ServiceAdditionalAvailabilityService;
import org.openmrs.module.appointments.web.contract.ServiceAdditionalAvailabilityRequest;
import org.openmrs.module.appointments.web.mapper.ServiceAdditionalAvailabilityMapper;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.v1_0.controller.BaseRestController;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Date-specific extra availability windows for an appointment service,
 * added on top of the service's recurring weekly availability.
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + "/appointmentService/additionalAvailability")
public class ServiceAdditionalAvailabilityController extends BaseRestController {

    private final Log log = LogFactory.getLog(this.getClass());

    @Autowired
    private ServiceAdditionalAvailabilityService serviceAdditionalAvailabilityService;

    @Autowired
    private AppointmentServiceDefinitionService appointmentServiceDefinitionService;

    @Autowired
    private ServiceAdditionalAvailabilityMapper mapper;

    @RequestMapping(method = RequestMethod.POST)
    @ResponseBody
    public ResponseEntity<Object> create(@RequestBody ServiceAdditionalAvailabilityRequest request) {
        ServiceAdditionalAvailability availability = mapper.fromRequest(request);
        List<ServiceAdditionalAvailability> saved = serviceAdditionalAvailabilityService
                .save(Collections.singletonList(availability));
        return new ResponseEntity<>(mapper.constructResponse(saved.get(0)), HttpStatus.OK);
    }

    @RequestMapping(method = RequestMethod.POST, value = "/batch")
    @ResponseBody
    public ResponseEntity<Object> createAll(@RequestBody List<ServiceAdditionalAvailabilityRequest> requests) {
        List<ServiceAdditionalAvailability> availabilities = new ArrayList<>();
        if (requests != null) {
            for (ServiceAdditionalAvailabilityRequest request : requests) {
                availabilities.add(mapper.fromRequest(request));
            }
        }
        List<ServiceAdditionalAvailability> saved = serviceAdditionalAvailabilityService.save(availabilities);
        return new ResponseEntity<>(mapper.constructResponse(saved), HttpStatus.OK);
    }

    @RequestMapping(method = RequestMethod.POST, value = "/{uuid}")
    @ResponseBody
    public ResponseEntity<Object> update(@PathVariable("uuid") String uuid,
            @RequestBody ServiceAdditionalAvailabilityRequest request) {
        if (serviceAdditionalAvailabilityService.getByUuid(uuid) == null) {
            return new ResponseEntity<>("Service additional availability not found", HttpStatus.NOT_FOUND);
        }
        ServiceAdditionalAvailability updated = serviceAdditionalAvailabilityService.update(uuid,
                mapper.changesFromRequest(request));
        return new ResponseEntity<>(mapper.constructResponse(updated), HttpStatus.OK);
    }

    @RequestMapping(method = RequestMethod.GET)
    @ResponseBody
    public ResponseEntity<Object> search(
            @RequestParam(value = "serviceUuid", required = false) String serviceUuid,
            @RequestParam(value = "fromDate", required = false) String fromDate,
            @RequestParam(value = "toDate", required = false) String toDate,
            @RequestParam(value = "includeVoided", required = false, defaultValue = "false") boolean includeVoided) {
        AppointmentServiceDefinition service = null;
        if (StringUtils.isNotBlank(serviceUuid)) {
            service = appointmentServiceDefinitionService.getAppointmentServiceByUuid(serviceUuid);
            if (service == null) {
                throw new APIException("Invalid service or service not found");
            }
        }
        List<ServiceAdditionalAvailability> results = serviceAdditionalAvailabilityService.search(service,
                mapper.parseOptionalDate(fromDate, "fromDate"), mapper.parseOptionalDate(toDate, "toDate"),
                includeVoided);
        return new ResponseEntity<>(mapper.constructResponse(results), HttpStatus.OK);
    }

    @RequestMapping(method = RequestMethod.GET, value = "/{uuid}")
    @ResponseBody
    public ResponseEntity<Object> getByUuid(@PathVariable("uuid") String uuid) {
        ServiceAdditionalAvailability availability = serviceAdditionalAvailabilityService.getByUuid(uuid);
        if (availability == null) {
            return new ResponseEntity<>("Service additional availability not found", HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(mapper.constructResponse(availability), HttpStatus.OK);
    }

    @RequestMapping(method = RequestMethod.DELETE, value = "/{uuid}")
    @ResponseBody
    public ResponseEntity<Object> voidAvailability(@PathVariable("uuid") String uuid,
            @RequestParam(value = "voidReason", required = false) String voidReason) {
        ServiceAdditionalAvailability availability = serviceAdditionalAvailabilityService.getByUuid(uuid);
        if (availability == null) {
            return new ResponseEntity<>("Service additional availability not found", HttpStatus.NOT_FOUND);
        }
        if (!availability.getVoided()) {
            serviceAdditionalAvailabilityService.voidAdditionalAvailability(availability, voidReason);
        }
        return new ResponseEntity<>(HttpStatus.NO_CONTENT);
    }

    @ExceptionHandler({APIException.class, RuntimeException.class})
    public ResponseEntity<Object> handleException(Exception ex) {
        log.error("Exception in ServiceAdditionalAvailabilityController", ex);
        Map<String, Object> errors = new HashMap<>();
        errors.put("message", ex.getMessage());
        return new ResponseEntity<>(errors, HttpStatus.BAD_REQUEST);
    }
}
