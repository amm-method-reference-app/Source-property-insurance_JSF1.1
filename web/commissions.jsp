<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Commissions"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{billingBean.readyCommissions}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:form id="filterForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="cmStatus" value="Show commissions that are"/>
<h:selectOneMenu id="cmStatus" value="#{billingBean.commissionStatus}">
<f:selectItems value="#{billingBean.commissionStatusItems}"/>
</h:selectOneMenu>
<h:commandButton id="show" value="Show" action="#{billingBean.showCommissions}" styleClass="btn"/>
</h:form>

<h:outputText value="No commissions with this status." styleClass="empty" rendered="#{empty billingBean.commissions}"/>
<h:form id="listForm" rendered="#{not empty billingBean.commissions}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:dataTable id="commissions" value="#{billingBean.commissions}" var="c" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="Commission"/></f:facet>
<h:outputText value="#{c['commission_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{c['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Agent"/></f:facet>
<h:outputText value="#{c['agent_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{c['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{c['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Accrued"/></f:facet>
<h:outputText value="#{c['accrued_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Action"/></f:facet>
<h:commandLink id="pay" action="#{billingBean.payCommission}" styleClass="btn row-btn" rendered="#{c['status_code'] == 'ACCRUED' and sessionBean.perm['billing.write']}">
<f:param name="cid" value="#{c['commission_id']}"/>
<h:outputText value="Mark paid"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
