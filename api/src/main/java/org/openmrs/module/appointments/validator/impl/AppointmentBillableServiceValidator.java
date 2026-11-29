package org.openmrs.module.appointments.validator.impl;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Location;
import org.openmrs.api.context.Context;
import org.openmrs.module.appointments.model.Appointment;
import org.openmrs.module.appointments.validator.AppointmentValidator;
import org.openmrs.module.billing.api.IBillableItemsService;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.BillableServiceStatus;
import org.openmrs.module.billing.api.model.CashierItemPrice;

import java.util.List;
import java.util.Objects;

/**
 * Checks the per-appointment billable service override before save, because bill create/sync runs
 * after save in its own transaction and its failures are only logged.
 */
public class AppointmentBillableServiceValidator implements AppointmentValidator {

    @Override
    public void validate(Appointment appointment, List<String> errors) {
        if (appointment == null) {
            return;
        }
        String override = appointment.getBillableServiceUuid();
        if (StringUtils.isNotBlank(override)) {
            validateOverride(appointment, override, errors);
        }
    }

    private void validateOverride(Appointment appointment, String billableServiceUuid, List<String> errors) {
        BillableService billableService = billableItemsService().getByUuid(billableServiceUuid);
        if (billableService == null) {
            errors.add("Billable service not found: " + billableServiceUuid);
            return;
        }
        if (Boolean.TRUE.equals(billableService.getRetired())
                || BillableServiceStatus.DISABLED.equals(billableService.getServiceStatus())) {
            errors.add("Billable service is retired or disabled: " + billableServiceUuid);
            return;
        }
        if (!hasPrice(billableService)) {
            errors.add("No price configured for billable service: " + billableServiceUuid);
            return;
        }

        // Any clinic of the same organization is allowed; another organization's (tenant's) service is not
        Location serviceLocation = appointment.getService() != null ? appointment.getService().getLocation() : null;
        if (isOutsideServiceOrganization(billableService.getLocation(), serviceLocation)
                || isOutsideUserOrganization(billableService.getLocation())) {
            errors.add("Billable service " + billableService.getName() + " not found");
        }
    }

    private boolean isOutsideServiceOrganization(Location billableServiceLocation, Location serviceLocation) {
        Location organization = serviceLocation != null ? serviceLocation.getParentLocation() : null;
        return billableServiceLocation != null && organization != null && !isWithin(billableServiceLocation, organization);
    }

    private boolean isOutsideUserOrganization(Location billableServiceLocation) {
        Location userParent = userSessionLocation();
        return userParent != null && billableServiceLocation != null && !isWithin(billableServiceLocation, userParent);
    }

    private boolean isWithin(Location location, Location parent) {
        for (Location current = location; current != null; current = current.getParentLocation()) {
            if (StringUtils.equals(current.getUuid(), parent.getUuid())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasPrice(BillableService billableService) {
        List<CashierItemPrice> prices = billableService.getServicePrices();
        return prices != null && prices.stream().map(CashierItemPrice::getPrice).anyMatch(Objects::nonNull);
    }

    IBillableItemsService billableItemsService() {
        return Context.getService(IBillableItemsService.class);
    }

    Location userSessionLocation() {
        return Context.getUserContext() != null ? Context.getUserContext().getLocation() : null;
    }
}
