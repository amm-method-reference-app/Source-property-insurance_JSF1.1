<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Policies"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Find a policy" styleClass="sec"/>
<h:form id="searchForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="sPolicy" value="Policy number"/>
<h:inputText id="sPolicy" value="#{policyBean.searchForm['policy_no']}" size="16" maxlength="14"/>
<h:outputLabel for="sCust" value="Customer number"/>
<h:inputText id="sCust" value="#{policyBean.searchForm['customer_no']}" size="14" maxlength="12"/>
<h:outputLabel for="sStatus" value="Status"/>
<h:selectOneMenu id="sStatus" value="#{policyBean.searchForm['status_code']}">
<f:selectItem itemValue="" itemLabel="(any)"/>
<f:selectItem itemValue="QUOTED" itemLabel="QUOTED"/>
<f:selectItem itemValue="REFERRED" itemLabel="REFERRED"/>
<f:selectItem itemValue="DECLINED" itemLabel="DECLINED"/>
<f:selectItem itemValue="BOUND" itemLabel="BOUND"/>
<f:selectItem itemValue="CANCELLED" itemLabel="CANCELLED"/>
<f:selectItem itemValue="EXPIRED" itemLabel="EXPIRED"/>
<f:selectItem itemValue="RENEWED" itemLabel="RENEWED"/>
</h:selectOneMenu>
</h:panelGrid>
<h:commandButton id="search" value="Search" action="#{policyBean.search}" styleClass="btn"/>
</h:form>

<h:outputText value="No policies match. Change the search and try again." styleClass="empty" rendered="#{policyBean.searched and empty policyBean.results}"/>
<h:dataTable id="results" value="#{policyBean.results}" var="row" styleClass="grid" rowClasses="odd,even" rendered="#{not empty policyBean.results}">
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputLink value="policy.faces">
<f:param name="id" value="#{row['policy_id']}"/>
<h:outputText value="#{row['policy_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Customer"/></f:facet>
<h:outputText value="#{row['customer_no']} #{row['customer_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{row['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Effective"/></f:facet>
<h:outputText value="#{row['effective_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Expires"/></f:facet>
<h:outputText value="#{row['expires_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Premium"/></f:facet>
<h:outputText value="#{row['premium_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
</h:dataTable>

<h:panelGroup rendered="#{sessionBean.perm['policy.write']}">
<h:outputText value="Expire policies that are past their end date" styleClass="sec"/>
<h:form id="expireForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="exAsOf" value="As-of date (yyyy-mm-dd)"/>
<h:inputText id="exAsOf" value="#{policyBean.expireForm['as_of']}" size="12" maxlength="10"/>
<h:commandButton id="expire" value="Expire policies" action="#{policyBean.expire}" styleClass="btn"/>
</h:form>
<p class="note">To start a quote, open a customer and choose a property.</p>
</h:panelGroup>
<%@ include file="/includes/footer.jspf" %>
</f:view>
