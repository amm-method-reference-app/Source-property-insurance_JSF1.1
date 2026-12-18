<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Reinsurance"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{reinsuranceBean.readyTreaties}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Treaties" styleClass="sec"/>
<h:outputText value="No treaties yet. Create one below." styleClass="empty" rendered="#{empty reinsuranceBean.treaties}"/>
<h:form id="treatyList" rendered="#{not empty reinsuranceBean.treaties}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:dataTable id="treaties" value="#{reinsuranceBean.treaties}" var="t" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="Code"/></f:facet>
<h:outputText value="#{t['treaty_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Name"/></f:facet>
<h:outputText value="#{t['name']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Retention"/></f:facet>
<h:outputText value="#{t['retention_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Limit"/></f:facet>
<h:outputText value="#{t['limit_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Share (bp)"/></f:facet>
<h:outputText value="#{t['share_bp']}" styleClass="num"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Effective"/></f:facet>
<h:outputText value="#{t['effective_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Actions"/></f:facet>
<h:outputLink value="reinsurance.faces">
<f:param name="tid" value="#{t['treaty_id']}"/>
<h:outputText value="Show cessions"/>
</h:outputLink>
<h:commandLink id="cede" action="#{reinsuranceBean.cede}" styleClass="btn row-btn">
<f:param name="tid" value="#{t['treaty_id']}"/>
<h:outputText value="Cede bound policies"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>

<h:panelGroup rendered="#{reinsuranceBean.treatyId != ''}">
<h:outputText value="Cessions for the chosen treaty" styleClass="sec"/>
<h:outputText value="No policies have been ceded to this treaty." styleClass="empty" rendered="#{empty reinsuranceBean.cessions}"/>
<h:dataTable id="cessions" value="#{reinsuranceBean.cessions}" var="c" styleClass="grid" rowClasses="odd,even" rendered="#{not empty reinsuranceBean.cessions}">
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputText value="#{c['policy_no']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Premium"/></f:facet>
<h:outputText value="#{c['premium_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy limit"/></f:facet>
<h:outputText value="#{c['policy_limit_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Ceded"/></f:facet>
<h:outputText value="#{c['ceded_cents']}" styleClass="num"><f:converter converterId="piMoney"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="When"/></f:facet>
<h:outputText value="#{c['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
</h:dataTable>
</h:panelGroup>

<h:outputText value="Create a treaty" styleClass="sec"/>
<h:form id="treatyForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="trCode" value="Code (up to 12 characters)"/>
<h:inputText id="trCode" value="#{reinsuranceBean.treatyForm['treaty_code']}" size="14" maxlength="12"/>
<h:outputLabel for="trName" value="Name"/>
<h:inputText id="trName" value="#{reinsuranceBean.treatyForm['name']}" size="40" maxlength="80"/>
<h:outputLabel for="trRet" value="Retention (for example 100000.00)"/>
<h:inputText id="trRet" value="#{reinsuranceBean.treatyForm['retention']}" size="16" maxlength="18"/>
<h:outputLabel for="trLim" value="Treaty limit"/>
<h:inputText id="trLim" value="#{reinsuranceBean.treatyForm['limit']}" size="16" maxlength="18"/>
<h:outputLabel for="trShare" value="Share in basis points (1 to 10000)"/>
<h:inputText id="trShare" value="#{reinsuranceBean.treatyForm['share_bp']}" size="6" maxlength="5"/>
<h:outputLabel for="trEff" value="Effective (yyyy-mm-dd)"/>
<h:inputText id="trEff" value="#{reinsuranceBean.treatyForm['effective_on']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="create" value="Create the treaty" action="#{reinsuranceBean.createTreaty}" styleClass="btn"/>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
