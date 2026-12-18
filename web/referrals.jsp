<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib uri="http://java.sun.com/jsf/html" prefix="h" %>
<%@ taglib uri="http://java.sun.com/jsf/core" prefix="f" %>
<% String pageTitle = "Underwriting"; %>
<f:view>
<%@ include file="/includes/header.jspf" %>
<h:outputText value="#{underwritingBean.readyQueue}"/>
<h:messages styleClass="messages" infoClass="msg-info" warnClass="msg-warn" errorClass="msg-error" showSummary="true" showDetail="false"/>

<h:outputText value="Referrals" styleClass="sec"/>
<h:form id="filterForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="rStatus" value="Show"/>
<h:selectOneMenu id="rStatus" value="#{underwritingBean.statusFilter}">
<f:selectItems value="#{underwritingBean.statusItems}"/>
</h:selectOneMenu>
<h:commandButton id="refresh" value="Refresh" action="#{underwritingBean.refresh}" styleClass="btn"/>
</h:form>

<h:outputText value="No referrals with this status." styleClass="empty" rendered="#{empty underwritingBean.referrals}"/>
<h:form id="decideForm" rendered="#{not empty underwritingBean.referrals}">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:outputLabel for="dNote" value="Decision note (used by the Approve or Decline button you press)"/>
<h:inputText id="dNote" value="#{underwritingBean.note['text']}" size="60" maxlength="200"/>
<h:dataTable id="refs" value="#{underwritingBean.referrals}" var="r" styleClass="grid" rowClasses="odd,even">
<h:column>
<f:facet name="header"><h:outputText value="Referral"/></f:facet>
<h:outputText value="#{r['referral_id']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Policy"/></f:facet>
<h:outputLink value="policy.faces" rendered="#{sessionBean.perm['policy.read']}">
<f:param name="id" value="#{r['policy_id']}"/>
<h:outputText value="#{r['policy_no']}"/>
</h:outputLink>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Reason"/></f:facet>
<h:outputText value="#{r['reason']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Status"/></f:facet>
<h:outputText value="#{r['status_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Created"/></f:facet>
<h:outputText value="#{r['created_at']}"><f:converter converterId="piStamp"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Decision"/></f:facet>
<h:outputText value="#{r['decided_by']}: #{r['decision_note']}" rendered="#{r['status_code'] != 'OPEN'}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Decide"/></f:facet>
<h:commandLink id="approve" action="#{underwritingBean.approve}" styleClass="btn row-btn" rendered="#{r['status_code'] == 'OPEN'}">
<f:param name="rid" value="#{r['referral_id']}"/>
<h:outputText value="Approve"/>
</h:commandLink>
<h:commandLink id="decline" action="#{underwritingBean.decline}" styleClass="btn btn-danger row-btn" rendered="#{r['status_code'] == 'OPEN'}">
<f:param name="rid" value="#{r['referral_id']}"/>
<h:outputText value="Decline"/>
</h:commandLink>
</h:column>
</h:dataTable>
</h:form>

<h:outputText value="Postal code moratoria" styleClass="sec"/>
<h:outputText value="No moratoria are set." styleClass="empty" rendered="#{empty underwritingBean.moratoria}"/>
<h:dataTable id="mors" value="#{underwritingBean.moratoria}" var="m" styleClass="grid" rowClasses="odd,even" rendered="#{not empty underwritingBean.moratoria}">
<h:column>
<f:facet name="header"><h:outputText value="Postal code"/></f:facet>
<h:outputText value="#{m['postal_code']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="Reason"/></f:facet>
<h:outputText value="#{m['reason']}"/>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="From"/></f:facet>
<h:outputText value="#{m['start_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
<h:column>
<f:facet name="header"><h:outputText value="To"/></f:facet>
<h:outputText value="#{m['end_on']}"><f:converter converterId="piDate"/></h:outputText>
</h:column>
</h:dataTable>

<h:outputText value="Add a moratorium" styleClass="sec"/>
<h:form id="morForm">
<h:inputHidden value="#{sessionBean.formToken}"/>
<h:panelGrid columns="2" styleClass="form" columnClasses="lbl,txt">
<h:outputLabel for="mPostal" value="Postal code"/>
<h:inputText id="mPostal" value="#{underwritingBean.moratoriumForm['postal_code']}" size="10" maxlength="10"/>
<h:outputLabel for="mReason" value="Reason"/>
<h:inputText id="mReason" value="#{underwritingBean.moratoriumForm['reason']}" size="50" maxlength="200"/>
<h:outputLabel for="mStart" value="Start (yyyy-mm-dd)"/>
<h:inputText id="mStart" value="#{underwritingBean.moratoriumForm['start_on']}" size="12" maxlength="10"/>
<h:outputLabel for="mEnd" value="End (yyyy-mm-dd)"/>
<h:inputText id="mEnd" value="#{underwritingBean.moratoriumForm['end_on']}" size="12" maxlength="10"/>
</h:panelGrid>
<h:commandButton id="addMor" value="Add moratorium" action="#{underwritingBean.addMoratorium}" styleClass="btn"/>
</h:form>
<%@ include file="/includes/footer.jspf" %>
</f:view>
