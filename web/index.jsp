<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Home"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{dashboardBean.readyDashboard}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Work at a glance" styleClass="sec"/>
<h:outputText value="The counts are not available." styleClass="empty" rendered="#{dashboardBean.stats == null}"/>
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num" rendered="#{dashboardBean.stats != null}">
<h:outputText value="Customers"/>
<h:outputText value="#{dashboardBean.stats['customers']}"/>
<h:outputText value="Bound policies"/>
<h:outputText value="#{dashboardBean.stats['policies_bound']}"/>
<h:outputText value="Open claims"/>
<h:outputText value="#{dashboardBean.stats['open_claims']}"/>
<h:outputText value="Open invoices"/>
<h:outputText value="#{dashboardBean.stats['open_invoices']}"/>
<h:outputText value="Overdue invoices"/>
<h:outputText value="#{dashboardBean.stats['overdue_invoices']}"/>
<h:outputText value="Open tasks"/>
<h:outputText value="#{dashboardBean.stats['open_tasks']}"/>
<h:outputText value="Open underwriting referrals"/>
<h:outputText value="#{dashboardBean.stats['open_referrals']}"/>
</h:panelGrid>

<h:outputText value="Change your password" styleClass="sec"/>
<h:form id="pwForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="oldPw" value="Current password"/>
<h:inputSecret id="oldPw" value="#{dashboardBean.oldPassword}" size="24" maxlength="100" redisplay="false"/>
<h:outputLabel for="newPw" value="New password"/>
<h:inputSecret id="newPw" value="#{dashboardBean.newPassword}" size="24" maxlength="100" redisplay="false"/>
<h:outputLabel for="confPw" value="Repeat the new password"/>
<h:inputSecret id="confPw" value="#{dashboardBean.confirmPassword}" size="24" maxlength="100" redisplay="false"/>
</h:panelGrid>
<h:commandButton id="changePw" value="Change password" action="#{dashboardBean.changePassword}" styleClass="btn"/>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
