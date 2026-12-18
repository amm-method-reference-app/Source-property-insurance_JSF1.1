<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Customers"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Find a customer" styleClass="sec"/>
<h:form id="searchForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="sLast" value="Last name (starts with)"/>
<h:inputText id="sLast" value="#{customerBean.searchForm['last_name']}" size="24" maxlength="60"/>
<h:outputLabel for="sPostal" value="Postal code"/>
<h:inputText id="sPostal" value="#{customerBean.searchForm['postal_code']}" size="10" maxlength="10"/>
<h:outputLabel for="sNo" value="Customer number"/>
<h:inputText id="sNo" value="#{customerBean.searchForm['customer_no']}" size="14" maxlength="12"/>
</h:panelGrid>
<h:commandButton id="search" value="Search" action="#{customerBean.search}" styleClass="btn"/>
</h:form>

<h:outputText value="No customers match. Change the search and try again." styleClass="empty" rendered="#{customerBean.searched and empty customerBean.results}"/>
<h:dataTable id="results" value="#{customerBean.results}" var="row" styleClass="grid" headerClass="" rowClasses="odd,even" rendered="#{not empty customerBean.results}">
<h:column>
<f:facet name="header"><h:outputText value="Number"/></f:facet>
<h:outputLink value="customer.faces">
<f:param name="id" value="#{row['customer_id']}"/>
<h:outputText value="#{row['customer_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Last name"/></f:facet>
<h:outputText value="#{row['last_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="First name"/></f:facet>
<h:outputText value="#{row['first_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Address"/></f:facet>
<h:outputText value="#{row['address1']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="City"/></f:facet>
<h:outputText value="#{row['city']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Postal"/></f:facet>
<h:outputText value="#{row['postal_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{row['status_code']}"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['customer.write']}">
<h:outputText value="Add a customer" styleClass="sec"/>
<h:form id="newForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="nLast" value="Last name"/>
<h:inputText id="nLast" value="#{customerBean.newForm['last_name']}" size="30" maxlength="60"/>
<h:outputLabel for="nFirst" value="First name"/>
<h:inputText id="nFirst" value="#{customerBean.newForm['first_name']}" size="30" maxlength="60"/>
<h:outputLabel for="nEmail" value="Email"/>
<h:inputText id="nEmail" value="#{customerBean.newForm['email']}" size="34" maxlength="120"/>
<h:outputLabel for="nPhone" value="Phone"/>
<h:inputText id="nPhone" value="#{customerBean.newForm['phone']}" size="16" maxlength="20"/>
<h:outputLabel for="nAddr" value="Address"/>
<h:inputText id="nAddr" value="#{customerBean.newForm['address1']}" size="40" maxlength="100"/>
<h:outputLabel for="nCity" value="City"/>
<h:inputText id="nCity" value="#{customerBean.newForm['city']}" size="24" maxlength="60"/>
<h:outputLabel for="nState" value="State (two letters)"/>
<h:inputText id="nState" value="#{customerBean.newForm['state_code']}" size="3" maxlength="2"/>
<h:outputLabel for="nPostal" value="Postal code"/>
<h:inputText id="nPostal" value="#{customerBean.newForm['postal_code']}" size="10" maxlength="10"/>
</h:panelGrid>

<h:outputText value="Possible duplicates (same last name, first name and postal code):" styleClass="note" rendered="#{customerBean.checked and not empty customerBean.duplicates}"/>
<h:dataTable id="dups" value="#{customerBean.duplicates}" var="d" styleClass="grid" rowClasses="odd,even" rendered="#{customerBean.checked and not empty customerBean.duplicates}">
<h:column>
<f:facet name="header"><h:outputText value="Number"/></f:facet>
<h:outputLink value="customer.faces">
<f:param name="id" value="#{d['customer_id']}"/>
<h:outputText value="#{d['customer_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Name"/></f:facet>
<h:outputText value="#{d['first_name']} #{d['last_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Postal"/></f:facet>
<h:outputText value="#{d['postal_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{d['status_code']}"/>
</h:column>
</h:dataTable>
<h:outputText value="No duplicates found." styleClass="empty" rendered="#{customerBean.checked and empty customerBean.duplicates}"/>

<h:panelGroup rendered="#{customerBean.checked and not empty customerBean.duplicates}">
<h:selectBooleanCheckbox id="force" value="#{customerBean.forceCreate}"/>
<h:outputLabel for="force" value="Create the customer anyway"/>
</h:panelGroup>
<h:panelGroup>
<h:commandButton id="check" value="Check for duplicates" action="#{customerBean.checkDuplicates}" styleClass="btn btn-alt"/>
<h:commandButton id="create" value="Create customer" action="#{customerBean.create}" styleClass="btn"/>
</h:panelGroup>
</h:form>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
