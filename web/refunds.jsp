<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Refunds"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{billingBean.readyRefunds}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:form id="filterForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="rfStatus" value="Show refunds that are"/>
<h:selectOneMenu id="rfStatus" value="#{billingBean.refundStatus}">
<f:selectItems value="#{billingBean.refundStatusItems}"/>
</h:selectOneMenu>
<h:commandButton id="show" value="Show" action="#{billingBean.showRefunds}" styleClass="btn"/>
</h:form>

<h:outputText value="No refunds with this status." styleClass="empty" rendered="#{empty billingBean.refunds}"/>
<h:form id="listForm" rendered="#{not empty billingBean.refunds}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:dataTable id="refunds" value="#{billingBean.refunds}" var="r" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="Refund"/></f:facet>
<h:outputText value="#{r['refund_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{r['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{r['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Reason"/></f:facet>
<h:outputText value="#{r['reason']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{r['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Requested by"/></f:facet>
<h:outputText value="#{r['requested_by']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Decided by"/></f:facet>
<h:outputText value="#{r['approved_by']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Requested"/></f:facet>
<h:outputText value="#{r['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Decide"/></f:facet>
<h:commandLink id="approve" action="#{billingBean.approveRefund}" styleClass="btn row-btn" rendered="#{r['status_code'] == 'REQUESTED' and sessionBean.perm['refund.approve']}">
<f:param name="rid" value="#{r['refund_id']}"/>
<h:outputText value="Approve"/>
</h:commandLink>
<h:commandLink id="reject" action="#{billingBean.rejectRefund}" styleClass="btn btn-danger row-btn" rendered="#{r['status_code'] == 'REQUESTED' and sessionBean.perm['refund.approve']}">
<f:param name="rid" value="#{r['refund_id']}"/>
<h:outputText value="Reject"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>

<h:panelGroup rendered="#{sessionBean.perm['billing.write']}">
<h:outputText value="Request a refund" styleClass="sec"/>
<h:form id="requestForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="rqPolicy" value="Policy number"/>
<h:inputText id="rqPolicy" value="#{billingBean.refundForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="rqAmt" value="Amount (for example 80.00)"/>
<h:inputText id="rqAmt" value="#{billingBean.refundForm['amount']}" size="14" maxlength="16"/>
<h:outputLabel for="rqWhy" value="Reason"/>
<h:inputText id="rqWhy" value="#{billingBean.refundForm['reason']}" size="50" maxlength="200"/>
</h:panelGrid>
<h:commandButton id="request" value="Request the refund" action="#{billingBean.requestRefund}" styleClass="btn"/>
</h:form>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
