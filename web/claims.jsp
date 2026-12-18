<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Claims"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Find a claim" styleClass="sec"/>
<h:form id="searchForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="sClaim" value="Claim number"/>
<h:inputText id="sClaim" value="#{claimBean.searchForm['claim_no']}" size="16" maxlength="14"/>
<h:outputLabel for="sPolicy" value="Policy number"/>
<h:inputText id="sPolicy" value="#{claimBean.searchForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="sStatus" value="Status"/>
<h:selectOneMenu id="sStatus" value="#{claimBean.searchForm['status_code']}">
<f:selectItems value="#{claimBean.statusFilterItems}"/>
</h:selectOneMenu>
<h:outputLabel for="sCause" value="Cause"/>
<h:selectOneMenu id="sCause" value="#{claimBean.searchForm['cause_code']}">
<f:selectItems value="#{claimBean.causeFilterItems}"/>
</h:selectOneMenu>
</h:panelGrid>
<h:commandButton id="search" value="Search" action="#{claimBean.search}" styleClass="btn"/>
</h:form>

<h:outputText value="No claims match. Change the search and try again." styleClass="empty" rendered="#{claimBean.searched and empty claimBean.results}"/>
<h:dataTable id="results" value="#{claimBean.results}" var="row" styleClass="grid" rowClasses="odd,even" rendered="#{not empty claimBean.results}">
<h:column>
<f:facet name="header"><h:outputText value="Claim"/></f:facet>
<h:outputLink value="claim.faces">
<f:param name="id" value="#{row['claim_id']}"/>
<h:outputText value="#{row['claim_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{row['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Customer"/></f:facet>
<h:outputText value="#{row['customer_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Loss date"/></f:facet>
<h:outputText value="#{row['loss_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Cause"/></f:facet>
<h:outputText value="#{row['cause_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{row['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Fraud"/></f:facet>
<h:outputText value="#{row['fraud_status']} (#{row['fraud_score']})"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Assigned to"/></f:facet>
<h:outputText value="#{row['assigned_to']}"/>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['claim.write']}">
<h:outputText value="Report a loss (first notice of loss)" styleClass="sec"/>
<h:form id="fnolForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="fPolicy" value="Policy number"/>
<h:inputText id="fPolicy" value="#{claimBean.fnolForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="fLoss" value="Loss date (yyyy-mm-dd)"/>
<h:inputText id="fLoss" value="#{claimBean.fnolForm['loss_on']}" size="12" maxlength="10"/>
<h:outputLabel for="fCause" value="Cause"/>
<h:selectOneMenu id="fCause" value="#{claimBean.fnolForm['cause_code']}">
<f:selectItems value="#{claimBean.causeItems}"/>
</h:selectOneMenu>
<h:outputLabel for="fDesc" value="Description"/>
<h:inputTextarea id="fDesc" value="#{claimBean.fnolForm['description']}" rows="3" cols="60"/>
</h:panelGrid>
<h:commandButton id="fnol" value="Record the claim" action="#{claimBean.fnol}" styleClass="btn"/>
</h:form>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
