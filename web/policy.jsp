<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Policy"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{policyBean.readyDetail}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="No policy is selected. Find one on the policies page, or start a quote from a customer property." styleClass="empty" rendered="#{policyBean.detail == null and policyBean.property == null}"/>
<h:outputLink value="policies.faces" rendered="#{policyBean.detail == null and policyBean.property == null}"><h:outputText value="Go to the policies page"/></h:outputLink>

<%-- Quote worksheet: shown for a property when no policy is open --%>
<h:panelGroup rendered="#{policyBean.detail == null and policyBean.property != null}">
<h:outputText value="Quote worksheet" styleClass="sec"/>
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Property"/>
<h:outputText value="#{policyBean.property['address1']}, #{policyBean.property['city']} #{policyBean.property['state_code']} #{policyBean.property['postal_code']}"/>
<h:outputText value="Construction"/>
<h:outputText value="#{policyBean.property['construction_code']}"/>
<h:outputText value="Year built"/>
<h:outputText value="#{policyBean.property['year_built']}"/>
<h:outputText value="Flood zone"/>
<h:outputText value="#{policyBean.property['flood_zone']}"/>
<h:outputText value="Insured value"/>
<h:outputText value="#{policyBean.property['tiv_cents']}"><f:converter converterId="piMoney"/></h:outputText>
</h:panelGrid>
<h:form id="quoteForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="qLimit" value="Coverage limit (for example 250000.00)"/>
<h:inputText id="qLimit" value="#{policyBean.quoteForm['limit_cents']}" size="14" maxlength="16"/>
<h:outputLabel for="qDed" value="Deductible (for example 1000.00)"/>
<h:inputText id="qDed" value="#{policyBean.quoteForm['deductible_cents']}" size="12" maxlength="16"/>
<h:outputLabel for="qTerm" value="Term in months (6 to 12)"/>
<h:selectOneMenu id="qTerm" value="#{policyBean.quoteForm['term_months']}">
<f:selectItem itemValue="6" itemLabel="6"/>
<f:selectItem itemValue="12" itemLabel="12"/>
</h:selectOneMenu>
<h:outputLabel for="qEff" value="Effective date (yyyy-mm-dd)"/>
<h:inputText id="qEff" value="#{policyBean.quoteForm['effective_on']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="rate" value="Show the premium" action="#{policyBean.rate}" styleClass="btn btn-alt"/>
<h:commandButton id="quote" value="Save the quote" action="#{policyBean.quote}" styleClass="btn"/>
</h:form>
<h:panelGroup rendered="#{policyBean.rated != null}">
<h:outputText value="Rated premium" styleClass="sec"/>
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Premium"/>
<h:outputText value="#{policyBean.rated['premium_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Risk score"/>
<h:outputText value="#{policyBean.rated['risk_score']}"/>
<h:outputText value="Base premium"/>
<h:outputText value="#{policyBean.rated['base_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Base rate (basis points)"/>
<h:outputText value="#{policyBean.rated['base_bp']}"/>
<h:outputText value="Construction factor (bp)"/>
<h:outputText value="#{policyBean.rated['construction_factor_bp']}"/>
<h:outputText value="Protection factor (bp)"/>
<h:outputText value="#{policyBean.rated['protection_factor_bp']}"/>
<h:outputText value="Flood factor (bp)"/>
<h:outputText value="#{policyBean.rated['flood_factor_bp']}"/>
<h:outputText value="Deductible factor (bp)"/>
<h:outputText value="#{policyBean.rated['deductible_factor_bp']}"/>
<h:outputText value="Term factor (bp)"/>
<h:outputText value="#{policyBean.rated['term_factor_bp']}"/>
<h:outputText value="Referral reasons"/>
<h:outputText value="#{policyBean.rated['referral_reasons']}"/>
</h:panelGrid>
</h:panelGroup>
</h:panelGroup>

<%-- Policy detail --%>
<h:panelGroup rendered="#{policyBean.detail != null}">
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Policy number"/>
<h:outputText value="#{policyBean.detail['policy_no']}"/>
<h:outputText value="Customer"/>
<h:outputLink value="customer.faces" rendered="#{sessionBean.perm['customer.read']}">
<f:param name="id" value="#{policyBean.detail['customer_id']}"/>
<h:outputText value="#{policyBean.detail['customer_no']} #{policyBean.detail['customer_name']}"/>
</h:outputLink>
<h:outputText value="#{policyBean.detail['customer_no']} #{policyBean.detail['customer_name']}" rendered="#{not sessionBean.perm['customer.read']}"/>
<h:outputText value="Property"/>
<h:outputText value="#{policyBean.detail['property_address']}"/>
<h:outputText value="Status"/>
<h:outputText value="#{policyBean.detail['status_code']}" styleClass="status"/>
<h:outputText value="Effective"/>
<h:outputText value="#{policyBean.detail['effective_on']}"><f:converter converterId="piDate"/></h:outputText>
<h:outputText value="Expires"/>
<h:outputText value="#{policyBean.detail['expires_on']}"><f:converter converterId="piDate"/></h:outputText>
<h:outputText value="Term (months)"/>
<h:outputText value="#{policyBean.detail['term_months']}"/>
<h:outputText value="Limit"/>
<h:outputText value="#{policyBean.detail['limit_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Deductible"/>
<h:outputText value="#{policyBean.detail['deductible_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Premium"/>
<h:outputText value="#{policyBean.detail['premium_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Risk score"/>
<h:outputText value="#{policyBean.detail['risk_score']}"/>
<h:outputText value="Cancelled on"/>
<h:outputText value="#{policyBean.detail['cancelled_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:panelGrid>

<h:outputText value="Coverages" styleClass="sec"/>
<h:outputText value="No coverages." styleClass="empty" rendered="#{empty policyBean.coverages}"/>
<h:dataTable id="covs" value="#{policyBean.coverages}" var="cv" styleClass="grid" rowClasses="odd,even" rendered="#{not empty policyBean.coverages}">
<h:column>
<f:facet name="header"><h:outputText value="Coverage"/></f:facet>
<h:outputText value="#{cv['coverage_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Limit"/></f:facet>
<h:outputText value="#{cv['limit_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Premium"/></f:facet>
<h:outputText value="#{cv['premium_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['policy.write']}">
<h:outputText value="Actions" styleClass="sec"/>
<h:form id="actionForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:commandButton id="bind" value="Bind this policy" action="#{policyBean.bind}" styleClass="btn" rendered="#{policyBean.detail['status_code'] == 'QUOTED'}"/>
<h:commandButton id="reinstate" value="Reinstate this policy" action="#{policyBean.reinstate}" styleClass="btn btn-alt" rendered="#{policyBean.detail['status_code'] == 'CANCELLED'}"/>
</h:form>
<h:outputText value="A referred policy needs an underwriting decision before it can be bound." styleClass="note" rendered="#{policyBean.detail['status_code'] == 'REFERRED'}"/>

<h:form id="endorseForm" rendered="#{policyBean.detail['status_code'] == 'BOUND'}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputText value="Endorse (change limit or deductible)" styleClass="sec"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="enLimit" value="New limit"/>
<h:inputText id="enLimit" value="#{policyBean.endorseForm['limit_cents']}" size="14" maxlength="16"/>
<h:outputLabel for="enDed" value="New deductible"/>
<h:inputText id="enDed" value="#{policyBean.endorseForm['deductible_cents']}" size="12" maxlength="16"/>
</h:panelGrid>
<h:commandButton id="endorse" value="Record endorsement" action="#{policyBean.endorse}" styleClass="btn"/>
</h:form>

<h:form id="cancelForm" rendered="#{policyBean.detail['status_code'] == 'BOUND'}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputText value="Cancel" styleClass="sec"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="caOn" value="Cancel on (yyyy-mm-dd)"/>
<h:inputText id="caOn" value="#{policyBean.cancelForm['cancel_on']}" size="12" maxlength="10"/>
<h:outputLabel for="caWhy" value="Reason"/>
<h:inputText id="caWhy" value="#{policyBean.cancelForm['reason']}" size="40" maxlength="200"/>
</h:panelGrid>
<h:commandButton id="cancel" value="Cancel the policy" action="#{policyBean.cancel}" styleClass="btn btn-danger"/>
</h:form>

<h:form id="renewForm" rendered="#{policyBean.detail['status_code'] == 'BOUND' or policyBean.detail['status_code'] == 'EXPIRED'}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputText value="Renew" styleClass="sec"/>
<h:outputLabel for="reAsOf" value="As-of date (yyyy-mm-dd)"/>
<h:inputText id="reAsOf" value="#{policyBean.renewForm['as_of']}" size="12" maxlength="10"/>
<h:commandButton id="renew" value="Renew the policy" action="#{policyBean.renew}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:outputText value="History" styleClass="sec"/>
<h:outputText value="No events." styleClass="empty" rendered="#{empty policyBean.events}"/>
<h:dataTable id="evts" value="#{policyBean.events}" var="ev" styleClass="grid" rowClasses="odd,even" rendered="#{not empty policyBean.events}">
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{ev['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Event"/></f:facet>
<h:outputText value="#{ev['event_type']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{ev['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Detail"/></f:facet>
<h:outputText value="#{ev['detail']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{ev['created_by']}"/>
</h:column>
</h:dataTable>

<h:outputLink value="billing.faces" rendered="#{sessionBean.perm['billing.read']}"><h:outputText value="Find this policy's invoices"/></h:outputLink>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
