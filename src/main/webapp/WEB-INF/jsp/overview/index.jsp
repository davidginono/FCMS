<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="fcms-overview resource-statuses">
    <header class="app-page-header"><h1 class="app-page-title"><spring:message code="nav.overview"/></h1></header>
    <section class="erp-resource-section overview-period" aria-labelledby="period-title">
        <h2 id="period-title"><spring:message code="overview.period"/></h2>
        <div class="fcms-section-body">
            <c:choose>
                <c:when test="${empty overview.period()}">
                    <p role="status"><spring:message code="overview.noPeriod"/></p>
                    <c:if test="${accountingWorkspace and permissions.contains('accounting.read')}">
                        <a href="<c:url value='/accounting/config/periods'/>"><spring:message code="period.title"/></a>
                    </c:if>
                </c:when>
                <c:otherwise>
                    <dl class="overview-period-facts">
                        <div><dt><spring:message code="common.name"/></dt><dd><c:out value="${overview.period().name()}"/></dd></div>
                        <div><dt><spring:message code="period.startsOn"/></dt><dd><time datetime="${overview.period().startsOn()}"><c:out value="${appTime:display(overview.period().startsOn())}"/></time></dd></div>
                        <div><dt><spring:message code="period.endsOn"/></dt><dd><time datetime="${overview.period().endsOn()}"><c:out value="${appTime:display(overview.period().endsOn())}"/></time></dd></div>
                    </dl>
                </c:otherwise>
            </c:choose>
        </div>
    </section>
    <c:if test="${not empty overview.period()}">
        <div class="overview-queues">
            <c:forTokens items="mine,reviews" delims="," var="section">
                <c:set var="queue" value="${section eq 'mine' ? overview.mine() : overview.reviews()}"/>
                <section class="erp-resource-section overview-queue" aria-labelledby="queue-${section}">
                    <h2 id="queue-${section}"><spring:message code="overview.${section}"/></h2>
                    <c:choose>
                        <c:when test="${empty queue.rows()}"><div class="fcms-section-body overview-empty" role="status">
                            <spring:message code="overview.empty.${section}"/>
                        </div></c:when>
                        <c:otherwise>
                            <ul class="overview-items">
                                <c:forEach items="${queue.rows()}" var="item">
                                    <li><div class="overview-item-title">
                                        <a class="resource-table-id-link" href="<c:url value='${item.href()}'/>"><c:out value="${item.subject()}"/></a>
                                        <ui:detailStatus state="${item.state()}"/>
                                    </div>
                                    <div class="overview-item-meta"><span><spring:message code="${item.type()}"/> · <spring:message code="${item.nextAction()}"/></span>
                                        <time datetime="${item.date()}"><c:out value="${appTime:display(item.date())}"/></time>
                                    </div></li>
                                </c:forEach>
                            </ul>
                        </c:otherwise>
                    </c:choose>
                    <c:if test="${not empty queue.previous() or not empty queue.next() or (empty queue.rows() and not empty param[section])}">
                        <nav class="overview-pager" aria-labelledby="queue-${section}">
                            <c:forTokens items="first,previous,next" delims="," var="step">
                                <c:set var="token" value="${step eq 'previous' ? queue.previous() : queue.next()}"/>
                                <c:if test="${(step eq 'first' and not empty param[section]) or (step ne 'first' and not empty token)}">
                                    <c:set var="other" value="${section eq 'mine' ? 'reviews' : 'mine'}"/>
                                    <c:url var="pageUrl" value="/overview">
                                        <c:if test="${not empty param[other]}"><c:param name="${other}" value="${param[other]}"/></c:if>
                                        <c:if test="${step ne 'first'}"><c:param name="${section}" value="${token}"/></c:if>
                                    </c:url>
                                    <a href="<c:out value='${pageUrl}'/>#queue-${section}"><spring:message code="${step eq 'first' ? 'overview.first' : 'common.'.concat(step)}"/></a>
                                </c:if>
                            </c:forTokens>
                        </nav>
                    </c:if>
                </section>
            </c:forTokens>
        </div>
    </c:if>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
