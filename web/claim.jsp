<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Claim"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{claimBean.readyDetail}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="No claim is selected. Find one on the claims page." styleClass="empty" rendered="#{claimBean.detail == null}"/>
<h:outputLink value="claims.faces" rendered="#{claimBean.detail == null}"><h:outputText value="Go to the claims page"/></h:outputLink>

<h:panelGroup rendered="#{claimBean.detail != null}">
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Claim number"/>
<h:outputText value="#{claimBean.detail['claim_no']}"/>
<h:outputText value="Policy"/>
<h:outputLink value="policy.faces" rendered="#{sessionBean.perm['policy.read']}">
<f:param name="id" value="#{claimBean.detail['policy_id']}"/>
<h:outputText value="#{claimBean.detail['policy_no']}"/>
</h:outputLink>
<h:outputText value="Status"/>
<h:outputText value="#{claimBean.detail['status_code']}" styleClass="status"/>
<h:outputText value="Loss date"/>
<h:outputText value="#{claimBean.detail['loss_on']}"><f:converter converterId="piDate"/></h:outputText>
<h:outputText value="Reported"/>
<h:outputText value="#{claimBean.detail['reported_on']}"><f:converter converterId="piDate"/></h:outputText>
<h:outputText value="Cause"/>
<h:outputText value="#{claimBean.detail['cause_code']}"/>
<h:outputText value="Description"/>
<h:outputText value="#{claimBean.detail['description']}"/>
<h:outputText value="Assigned to"/>
<h:outputText value="#{claimBean.detail['assigned_to']}"/>
<h:outputText value="Fraud status"/>
<h:outputText value="#{claimBean.detail['fraud_status']}"/>
<h:outputText value="Fraud score"/>
<h:outputText value="#{claimBean.detail['fraud_score']}"/>
<h:outputText value="Policy limit"/>
<h:outputText value="#{claimBean.detail['policy_limit_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Indemnity reserve"/>
<h:outputText value="#{claimBean.detail['indemnity_reserve_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Expense reserve"/>
<h:outputText value="#{claimBean.detail['expense_reserve_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Paid"/>
<h:outputText value="#{claimBean.detail['paid_cents']}"><f:converter converterId="piMoney"/></h:outputText>
<h:outputText value="Recovered"/>
<h:outputText value="#{claimBean.detail['recovered_cents']}"><f:converter converterId="piMoney"/></h:outputText>
</h:panelGrid>

<h:outputText value="Fraud flags" styleClass="sec"/>
<h:outputText value="No fraud rules fired for this claim." styleClass="empty" rendered="#{empty claimBean.flags}"/>
<h:dataTable id="flags" value="#{claimBean.flags}" var="fl" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.flags}">
<h:column>
<f:facet name="header"><h:outputText value="Rule"/></f:facet>
<h:outputText value="#{fl['rule_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Points"/></f:facet>
<h:outputText value="#{fl['points']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Detail"/></f:facet>
<h:outputText value="#{fl['detail']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{fl['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['claim.write'] and claimBean.fraudFlagged}">
<h:form id="fraudForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputText value="Review the fraud flag" styleClass="sec"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="frOut" value="Outcome"/>
<h:selectOneMenu id="frOut" value="#{claimBean.fraudForm['outcome']}">
<f:selectItem itemValue="CLEARED" itemLabel="CLEARED (not fraud)"/>
<f:selectItem itemValue="CONFIRMED" itemLabel="CONFIRMED (fraud)"/>
</h:selectOneMenu>
<h:outputLabel for="frNote" value="Note"/>
<h:inputText id="frNote" value="#{claimBean.fraudForm['note']}" size="50" maxlength="200"/>
</h:panelGrid>
<h:commandButton id="fraud" value="Record the review" action="#{claimBean.reviewFraud}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:panelGroup rendered="#{sessionBean.perm['claim.write']}">
<h:outputText value="Handling" styleClass="sec"/>
<h:form id="assignForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="asUser" value="Assign to user name"/>
<h:inputText id="asUser" value="#{claimBean.assignForm['assignee']}" size="20" maxlength="40"/>
<h:commandButton id="assign" value="Assign" action="#{claimBean.assign}" styleClass="btn"/>
</h:form>
<h:form id="statusForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="stNew" value="Move to status"/>
<h:selectOneMenu id="stNew" value="#{claimBean.statusForm['new_status']}">
<f:selectItems value="#{claimBean.statusItems}"/>
</h:selectOneMenu>
<h:outputLabel for="stNote" value="Note"/>
<h:inputText id="stNote" value="#{claimBean.statusForm['note']}" size="40" maxlength="200"/>
<h:commandButton id="status" value="Change status" action="#{claimBean.changeStatus}" styleClass="btn"/>
</h:form>
<h:form id="noteForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="nNote" value="Add a note"/>
<h:inputText id="nNote" value="#{claimBean.noteForm['note']}" size="60" maxlength="300"/>
<h:commandButton id="note" value="Add note" action="#{claimBean.addNote}" styleClass="btn"/>
</h:form>
</h:panelGroup>

<h:outputText value="Reserves" styleClass="sec"/>
<h:outputText value="No reserves have been set." styleClass="empty" rendered="#{empty claimBean.reserves}"/>
<h:dataTable id="reserves" value="#{claimBean.reserves}" var="rs" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.reserves}">
<h:column>
<f:facet name="header"><h:outputText value="Type"/></f:facet>
<h:outputText value="#{rs['reserve_type']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{rs['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Set"/></f:facet>
<h:outputText value="#{rs['set_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{rs['set_by']}"/>
</h:column>
</h:dataTable>
<h:form id="reserveForm" rendered="#{sessionBean.perm['claim.reserve']}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="rsType" value="Reserve type"/>
<h:selectOneMenu id="rsType" value="#{claimBean.reserveForm['reserve_type']}">
<f:selectItems value="#{claimBean.reserveTypeItems}"/>
</h:selectOneMenu>
<h:outputLabel for="rsAmt" value="Amount"/>
<h:inputText id="rsAmt" value="#{claimBean.reserveForm['amount']}" size="14" maxlength="16"/>
<h:commandButton id="reserve" value="Set reserve" action="#{claimBean.setReserve}" styleClass="btn"/>
</h:form>

<h:outputText value="Payments" styleClass="sec"/>
<h:outputText value="No payments have been made." styleClass="empty" rendered="#{empty claimBean.payments}"/>
<h:dataTable id="payments" value="#{claimBean.payments}" var="py" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.payments}">
<h:column>
<f:facet name="header"><h:outputText value="Paid"/></f:facet>
<h:outputText value="#{py['paid_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{py['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Payee"/></f:facet>
<h:outputText value="#{py['payee']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Check or reference"/></f:facet>
<h:outputText value="#{py['check_ref']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{py['paid_by']}"/>
</h:column>
</h:dataTable>
<h:form id="payForm" rendered="#{sessionBean.perm['claim.pay']}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="pyAmt" value="Payment amount"/>
<h:inputText id="pyAmt" value="#{claimBean.payForm['amount']}" size="14" maxlength="16"/>
<h:outputLabel for="pyPayee" value="Payee"/>
<h:inputText id="pyPayee" value="#{claimBean.payForm['payee']}" size="30" maxlength="80"/>
<h:outputLabel for="pyRef" value="Check or reference"/>
<h:inputText id="pyRef" value="#{claimBean.payForm['check_ref']}" size="20" maxlength="30"/>
</h:panelGrid>
<h:commandButton id="pay" value="Pay the claim" action="#{claimBean.pay}" styleClass="btn"/>
</h:form>

<h:outputText value="Recoveries" styleClass="sec"/>
<h:outputText value="No recoveries." styleClass="empty" rendered="#{empty claimBean.recoveries}"/>
<h:dataTable id="recoveries" value="#{claimBean.recoveries}" var="rc" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.recoveries}">
<h:column>
<f:facet name="header"><h:outputText value="Source"/></f:facet>
<h:outputText value="#{rc['source_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{rc['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Received"/></f:facet>
<h:outputText value="#{rc['received_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
</h:dataTable>
<h:form id="recoverForm" rendered="#{sessionBean.perm['claim.write']}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="rcSrc" value="Source"/>
<h:inputText id="rcSrc" value="#{claimBean.recoverForm['source']}" size="30" maxlength="80"/>
<h:outputLabel for="rcAmt" value="Amount"/>
<h:inputText id="rcAmt" value="#{claimBean.recoverForm['amount']}" size="14" maxlength="16"/>
<h:commandButton id="recover" value="Record recovery" action="#{claimBean.recover}" styleClass="btn"/>
</h:form>

<h:outputText value="Activity" styleClass="sec"/>
<h:outputText value="No activity yet." styleClass="empty" rendered="#{empty claimBean.activities}"/>
<h:dataTable id="acts" value="#{claimBean.activities}" var="ac" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.activities}">
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{ac['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Note"/></f:facet>
<h:outputText value="#{ac['note']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="By"/></f:facet>
<h:outputText value="#{ac['created_by']}"/>
</h:column>
</h:dataTable>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
