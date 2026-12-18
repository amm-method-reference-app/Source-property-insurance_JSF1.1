<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Invoices"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Find invoices" styleClass="sec"/>
<h:form id="searchForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="sPolicy" value="Policy number"/>
<h:inputText id="sPolicy" value="#{billingBean.searchForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="sStatus" value="Status"/>
<h:selectOneMenu id="sStatus" value="#{billingBean.searchForm['status_code']}">
<f:selectItems value="#{billingBean.invoiceStatusItems}"/>
</h:selectOneMenu>
<h:outputLabel for="sOver" value="Overdue only"/>
<h:selectBooleanCheckbox id="sOver" value="#{billingBean.overdueOnly}"/>
</h:panelGrid>
<h:commandButton id="search" value="Search" action="#{billingBean.search}" styleClass="btn"/>
</h:form>

<h:outputText value="No invoices match. Change the search and try again." styleClass="empty" rendered="#{billingBean.searched and empty billingBean.results}"/>
<h:dataTable id="results" value="#{billingBean.results}" var="row" styleClass="grid" rowClasses="odd,even" rendered="#{not empty billingBean.results}">
<h:column>
<f:facet name="header"><h:outputText value="Invoice"/></f:facet>
<h:outputLink value="invoice.faces">
<f:param name="id" value="#{row['invoice_id']}"/>
<h:outputText value="#{row['invoice_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{row['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Due"/></f:facet>
<h:outputText value="#{row['due_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Amount"/></f:facet>
<h:outputText value="#{row['amount_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Paid"/></f:facet>
<h:outputText value="#{row['paid_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Balance"/></f:facet>
<h:outputText value="#{row['balance_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{row['status_code']}"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['billing.write']}">
<h:outputText value="Create a payment plan" styleClass="sec"/>
<p class="note">Splits the premium of a bound policy into equal invoices.</p>
<h:form id="planForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="plPolicy" value="Policy number"/>
<h:inputText id="plPolicy" value="#{billingBean.planForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="plN" value="Number of installments (2 to 12)"/>
<h:inputText id="plN" value="#{billingBean.planForm['installments']}" size="4" maxlength="2"/>
</h:panelGrid>
<h:commandButton id="plan" value="Create the plan" action="#{billingBean.createPlan}" styleClass="btn"/>
</h:form>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
