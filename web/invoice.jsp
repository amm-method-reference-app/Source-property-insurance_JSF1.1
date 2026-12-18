<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Invoice"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{billingBean.readyInvoice}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="No invoice is selected. Find one on the invoices page." styleClass="empty" rendered="#{billingBean.invoice == null}"/>
<h:outputLink value="billing.faces" rendered="#{billingBean.invoice == null}"><h:outputText value="Go to the invoices page"/></h:outputLink>

<h:panelGroup rendered="#{billingBean.invoice != null}">
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Invoice number"/>
<h:outputText value="#{billingBean.invoice['invoice_no']}"/>
<h:outputText value="Policy"/>
<h:outputLink value="policy.faces" rendered="#{sessionBean.perm['policy.read']}">
<f:param name="id" value="#{billingBean.invoice['policy_id']}"/>
<h:outputText value="#{billingBean.invoice['policy_no']}"/>
</h:outputLink>
<h:outputText value="Status"/>
<h:outputText value="#{billingBean.invoice['status_code']}" styleClass="status"/>
<h:outputText value="Due"/>
<h:outputText value="#{billingBean.invoice['due_on']}"><f:converter converterId="piDate"/></h:outputText>
<h:outputText value="Amount"/>
<h:outputText value="#{billingBean.invoice['amount_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Paid"/>
<h:outputText value="#{billingBean.invoice['paid_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Balance"/>
<h:outputText value="#{billingBean.invoice['balance_cents']}"><f:converter converterId="piMoney"/></h:outputText>
</h:panelGrid>

<h:outputText value="Payments" styleClass="sec"/>
<h:outputText value="No payments have been recorded." styleClass="empty" rendered="#{empty billingBean.payments}"/>
<h:dataTable id="payments" value="#{billingBean.payments}" var="py" styleClass="grid" rowClasses="odd,even" rendered="#{not empty billingBean.payments}">
<h:column>
<f:facet name="header"><h:outputText value="Received"/></f:facet>
<h:outputText value="#{py['received_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{py['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Method"/></f:facet>
<h:outputText value="#{py['method_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Reference"/></f:facet>
<h:outputText value="#{py['reference']}"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['billing.write'] and billingBean.invoice['status_code'] != 'PAID' and billingBean.invoice['status_code'] != 'VOID'}">
<h:outputText value="Record a payment" styleClass="sec"/>
<h:form id="payForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="pyAmt" value="Amount (for example 125.50)"/>
<h:inputText id="pyAmt" value="#{billingBean.payForm['amount']}" size="14" maxlength="16"/>
<h:outputLabel for="pyMethod" value="Method"/>
<h:selectOneMenu id="pyMethod" value="#{billingBean.payForm['method']}">
<f:selectItems value="#{billingBean.methodItems}"/>
</h:selectOneMenu>
<h:outputLabel for="pyRef" value="Reference"/>
<h:inputText id="pyRef" value="#{billingBean.payForm['reference']}" size="24" maxlength="40"/>
</h:panelGrid>
<h:commandButton id="pay" value="Record payment" action="#{billingBean.recordPayment}" styleClass="btn"/>
</h:form>
</h:panelGroup>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
