<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Reports"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Policy report" styleClass="sec"/>
<h:form id="policyReport">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="ppStatus" value="Status"/>
<h:selectOneMenu id="ppStatus" value="#{reportBean.policyForm['status_code']}">
<f:selectItems value="#{reportBean.policyStatusItems}"/>
</h:selectOneMenu>
<h:outputLabel for="ppState" value="State (two letters)"/>
<h:inputText id="ppState" value="#{reportBean.policyForm['state_code']}" size="3" maxlength="2"/>
<h:outputLabel for="ppFrom" value="Effective from (yyyy-mm-dd)"/>
<h:inputText id="ppFrom" value="#{reportBean.policyForm['effective_from']}" size="12" maxlength="10"/>
<h:outputLabel for="ppTo" value="Effective to (yyyy-mm-dd)"/>
<h:inputText id="ppTo" value="#{reportBean.policyForm['effective_to']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="runPolicies" value="Run the report" action="#{reportBean.runPolicies}" styleClass="btn"/>
</h:form>
<h:outputText value="No policies match these filters." styleClass="empty" rendered="#{reportBean.policyEmpty}"/>
<div class="overflow"><h:outputText value="#{reportBean.policyHtml}" escape="false" rendered="#{reportBean.policyRan and not reportBean.policyEmpty}"/></div>
<h:outputLink value="export?#{reportBean.policyExportQuery}" rendered="#{reportBean.policyRan and not reportBean.policyEmpty and reportBean.canExport}"><h:outputText value="Download this report as CSV"/></h:outputLink>

<h:outputText value="Claims report" styleClass="sec"/>
<h:form id="claimReport">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="ccStatus" value="Status"/>
<h:selectOneMenu id="ccStatus" value="#{reportBean.claimForm['status_code']}">
<f:selectItems value="#{reportBean.claimStatusItems}"/>
</h:selectOneMenu>
<h:outputLabel for="ccCause" value="Cause"/>
<h:selectOneMenu id="ccCause" value="#{reportBean.claimForm['cause_code']}">
<f:selectItems value="#{reportBean.causeItems}"/>
</h:selectOneMenu>
<h:outputLabel for="ccFrom" value="Reported from (yyyy-mm-dd)"/>
<h:inputText id="ccFrom" value="#{reportBean.claimForm['reported_from']}" size="12" maxlength="10"/>
<h:outputLabel for="ccTo" value="Reported to (yyyy-mm-dd)"/>
<h:inputText id="ccTo" value="#{reportBean.claimForm['reported_to']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="runClaims" value="Run the report" action="#{reportBean.runClaims}" styleClass="btn"/>
</h:form>
<h:outputText value="No claims match these filters." styleClass="empty" rendered="#{reportBean.claimEmpty}"/>
<div class="overflow"><h:outputText value="#{reportBean.claimHtml}" escape="false" rendered="#{reportBean.claimRan and not reportBean.claimEmpty}"/></div>
<h:outputLink value="export?#{reportBean.claimExportQuery}" rendered="#{reportBean.claimRan and not reportBean.claimEmpty and reportBean.canExport}"><h:outputText value="Download this report as CSV"/></h:outputLink>

<h:outputText value="Billing aging" styleClass="sec"/>
<h:form id="agingReport">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="agAsOf" value="As-of date (yyyy-mm-dd)"/>
<h:inputText id="agAsOf" value="#{reportBean.agingForm['as_of']}" size="12" maxlength="10"/>
<h:commandButton id="runAging" value="Run the report" action="#{reportBean.runAging}" styleClass="btn"/>
</h:form>
<h:outputText value="There are no open invoices to age." styleClass="empty" rendered="#{reportBean.agingEmpty}"/>
<div class="overflow"><h:outputText value="#{reportBean.agingHtml}" escape="false" rendered="#{reportBean.agingRan and not reportBean.agingEmpty}"/></div>
<h:outputLink value="export?#{reportBean.agingExportQuery}" rendered="#{reportBean.agingRan and not reportBean.agingEmpty and reportBean.canExport}"><h:outputText value="Download this report as CSV"/></h:outputLink>

<h:outputText value="Operations summary (job runs)" styleClass="sec"/>
<h:form id="opsReport">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:commandButton id="runOps" value="Run the report" action="#{reportBean.runOperations}" styleClass="btn"/>
</h:form>
<h:outputText value="No jobs have run yet." styleClass="empty" rendered="#{reportBean.opsEmpty}"/>
<div class="overflow"><h:outputText value="#{reportBean.opsHtml}" escape="false" rendered="#{reportBean.opsRan and not reportBean.opsEmpty}"/></div>
<%@ include file="/includes/footer.jspf" %>
</f:view>
