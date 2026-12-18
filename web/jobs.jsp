<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Batch jobs"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{adminBean.readyJobs}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:panelGroup rendered="#{sessionBean.perm['job.run']}">
<h:outputText value="Run a job" styleClass="sec"/>
<h:form id="runForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="jbName" value="Job"/>
<h:selectOneMenu id="jbName" value="#{adminBean.jobForm['job_name']}">
<f:selectItems value="#{adminBean.jobItems}"/>
</h:selectOneMenu>
<h:outputLabel for="jbAsOf" value="As-of date (yyyy-mm-dd, blank for today)"/>
<h:inputText id="jbAsOf" value="#{adminBean.jobForm['as_of']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="run" value="Run the job" action="#{adminBean.runJob}" styleClass="btn"/>
</h:form>
<h:panelGroup rendered="#{not empty adminBean.jobResult}">
<h:outputText value="Last result:" styleClass="note"/>
<h:panelGrid columns="2" styleClass="props" columnClasses="lbl,num">
<h:outputText value="Status"/>
<h:outputText value="#{adminBean.jobResult['status']}"/>
<h:outputText value="Rows changed"/>
<h:outputText value="#{adminBean.jobResult['rows_changed']}"/>
<h:outputText value="Message"/>
<h:outputText value="#{adminBean.jobResult['message']}"/>
</h:panelGrid>
</h:panelGroup>
</h:panelGroup>

<h:outputText value="Recent job runs" styleClass="sec"/>
<h:outputText value="No jobs have run yet." styleClass="empty" rendered="#{empty adminBean.jobRuns}"/>
<div class="overflow">
<h:dataTable id="jobRuns" value="#{adminBean.jobRuns}" var="j" styleClass="grid" rowClasses="odd,even" rendered="#{not empty adminBean.jobRuns}">
<h:column>
<f:facet name="header"><h:outputText value="Job"/></f:facet>
<h:outputText value="#{j['job_name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Started"/></f:facet>
<h:outputText value="#{j['started_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Finished"/></f:facet>
<h:outputText value="#{j['finished_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{j['status']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Rows changed"/></f:facet>
<h:outputText value="#{j['rows_changed']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Started by"/></f:facet>
<h:outputText value="#{j['started_by']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Message"/></f:facet>
<h:outputText value="#{j['message']}"/>
</h:column>
</h:dataTable>
</div>
<%@ include file="/includes/footer.jspf" %>
</f:view>
