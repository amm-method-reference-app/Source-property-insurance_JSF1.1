<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Tasks"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{taskBean.readyTasks}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:form id="filterForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="tfUser" value="Assigned to (blank for everyone)"/>
<h:inputText id="tfUser" value="#{taskBean.assignedTo}" size="20" maxlength="40"/>
<h:outputLabel for="tfOver" value="Overdue only"/>
<h:selectBooleanCheckbox id="tfOver" value="#{taskBean.overdueOnly}"/>
<h:commandButton id="refresh" value="Show" action="#{taskBean.refresh}" styleClass="btn"/>
</h:form>

<h:outputText value="There are no open tasks." styleClass="empty" rendered="#{empty taskBean.tasks}"/>
<h:form id="listForm" rendered="#{not empty taskBean.tasks}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:dataTable id="tasks" value="#{taskBean.tasks}" var="t" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="Task"/></f:facet>
<h:outputText value="#{t['title']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Kind"/></f:facet>
<h:outputText value="#{t['task_kind']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Due"/></f:facet>
<h:outputText value="#{t['due_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Assigned to"/></f:facet>
<h:outputText value="#{t['assigned_to']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Related"/></f:facet>
<h:outputText value="#{t['related_type']} #{t['related_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{t['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Action"/></f:facet>
<h:commandLink id="done" action="#{taskBean.complete}" styleClass="btn row-btn" rendered="#{t['status_code'] == 'OPEN'}">
<f:param name="tid" value="#{t['task_id']}"/>
<h:outputText value="Complete"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>

<h:outputText value="Create a task" styleClass="sec"/>
<h:form id="createForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="ctTitle" value="Title"/>
<h:inputText id="ctTitle" value="#{taskBean.taskForm['title']}" size="50" maxlength="120"/>
<h:outputLabel for="ctKind" value="Kind"/>
<h:selectOneMenu id="ctKind" value="#{taskBean.taskForm['task_kind']}">
<f:selectItem itemValue="FOLLOW_UP" itemLabel="FOLLOW_UP"/>
<f:selectItem itemValue="REFERRAL" itemLabel="REFERRAL"/>
<f:selectItem itemValue="COLLECTION" itemLabel="COLLECTION"/>
<f:selectItem itemValue="FRAUD_REVIEW" itemLabel="FRAUD_REVIEW"/>
</h:selectOneMenu>
<h:outputLabel for="ctDue" value="Due (yyyy-mm-dd)"/>
<h:inputText id="ctDue" value="#{taskBean.taskForm['due_on']}" size="12" maxlength="10"/>
<h:outputLabel for="ctWho" value="Assign to user name (optional)"/>
<h:inputText id="ctWho" value="#{taskBean.taskForm['assigned_to']}" size="20" maxlength="40"/>
<h:outputLabel for="ctRel" value="Related to (optional)"/>
<h:selectOneMenu id="ctRel" value="#{taskBean.taskForm['related_type']}">
<f:selectItem itemValue="" itemLabel="(nothing)"/>
<f:selectItem itemValue="CUSTOMER" itemLabel="CUSTOMER"/>
<f:selectItem itemValue="POLICY" itemLabel="POLICY"/>
<f:selectItem itemValue="CLAIM" itemLabel="CLAIM"/>
<f:selectItem itemValue="INVOICE" itemLabel="INVOICE"/>
</h:selectOneMenu>
<h:outputLabel for="ctRelId" value="Related id (number)"/>
<h:inputText id="ctRelId" value="#{taskBean.taskForm['related_id']}" size="10" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="create" value="Create the task" action="#{taskBean.create}" styleClass="btn"/>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
