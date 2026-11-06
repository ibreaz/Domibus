import {
  AfterViewChecked,
  AfterViewInit,
  ChangeDetectorRef,
  Component,
  OnInit,
  TemplateRef,
  ViewChild,
  ChangeDetectionStrategy
} from '@angular/core';
import {AlertService} from '../common/alert/alert.service';
import mix from '../common/mixins/mixin.utils';
import BaseListComponent from '../common/mixins/base-list.component';
import {ClientPageableListMixin} from '../common/mixins/pageable-list.mixin';
import moment from 'moment';
import {ConnectionMonitorEntry, ConnectionsMonitorService} from './support/connectionsmonitor.service';
import {ConnectionDetailsComponent} from './connection-details/connection-details.component';
import {ApplicationContextService} from '../common/application-context.service';
import {ComponentName} from '../common/component-name-decorator';
import {HttpClient, HttpErrorResponse, HttpParams} from '@angular/common/http';
import {PartyResponseRo} from '../party/support/party';
import {MatSelectChange} from '@angular/material/select';
import {DialogsService} from '../common/dialogs/dialogs.service';

/**
 * @author Ion Perpegel
 * @since 4.2
 *
 * Connections monitor form.
 */
@Component({
  // moduleId: module.id,
  templateUrl: 'connections.component.html',
  styleUrls: ['connections.component.css'],
  providers: [ConnectionsMonitorService],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
@ComponentName('Connection Monitoring')
export class ConnectionsComponent extends mix(BaseListComponent).with(ClientPageableListMixin)
  implements OnInit, AfterViewInit, AfterViewChecked {

  @ViewChild('rowActions') rowActions: TemplateRef<any>;
  @ViewChild('partyCellTemplate') partyCellTemplate: TemplateRef<any>;
  @ViewChild('operationalSettings') operationalSettingsTemplate: TemplateRef<any>;
  @ViewChild('operationalSettingsDialog') operationalSettingsDialogTemplate: TemplateRef<any>;
  @ViewChild('globalMonitoringSettingsDialog') globalMonitoringSettingsDialogTemplate: TemplateRef<any>;
  @ViewChild('connectionStatus') connectionStatusTemplate: TemplateRef<any>;
  allMonitored: boolean;
  allAllertable: boolean;
  allDeleteHistory: boolean;
  pushTestableResponderCount = 0;
  monitoredResponderCount = 0;
  alertableResponderCount = 0;
  deleteHistoryResponderCount = 0;
  currentSenderPartyId: any;
  sender: PartyResponseRo;
  allRows: ConnectionMonitorEntry[] = [];
  responderPartyFilter = '';
  selectedOperationalSettingsRow: ConnectionMonitorEntry;

  constructor(private applicationService: ApplicationContextService, private connectionsMonitorService: ConnectionsMonitorService,
              private alertService: AlertService, private changeDetector: ChangeDetectorRef,
              private http: HttpClient, private dialogsService: DialogsService) {
    super();
  }

  async ngOnInit() {
    super.ngOnInit();

    this.sender = await this.connectionsMonitorService.getSenderParty();
    let partyIds = this.sender.identifiers;
    partyIds.sort((id1, id2) => id1.partyId.localeCompare(id2.partyId));
    this.currentSenderPartyId = partyIds[0].partyId;

    this.loadServerData();
  }

  ngAfterViewInit() {
    this.initColumns();
  }

  ngAfterViewChecked() {
    this.changeDetector.detectChanges();
  }

  private async getDataAndSetResults() {
    let rows: ConnectionMonitorEntry[] = await this.connectionsMonitorService.getMonitors(this.currentSenderPartyId);
    rows.forEach(entry => {
      entry.senderPartyName = this.sender.name;
      entry.senderPartyId = this.currentSenderPartyId;
    });
    this.allRows = rows;
    if (this.allRows.length <= 5) {
      this.responderPartyFilter = '';
    }
    this.applyResponderPartyFilter();

    this.refreshAllMonitored();
    this.refreshAllAlertable();
    this.refreshAllDeleteOld();
  }

  onResponderPartyFilterChange(value: string) {
    this.responderPartyFilter = value;
    this.applyResponderPartyFilter();
    this.refreshAllMonitored();
    this.refreshAllAlertable();
    this.refreshAllDeleteOld();
  }

  clearResponderPartyFilter() {
    this.onResponderPartyFilterChange('');
  }

  private applyResponderPartyFilter() {
    const filterValue = (this.responderPartyFilter || '').trim().toLowerCase();
    const filteredRows = filterValue
      ? this.allRows.filter(entry =>
        (entry.partyName || '').toLowerCase().includes(filterValue)
        || (entry.partyId || '').toLowerCase().includes(filterValue))
      : this.allRows;

    super.rows = [...filteredRows];
    super.count = filteredRows.length;
    this.offset = 0;
  }

  private refreshAllMonitored() {
    const pushTestableRows = this.getPushTestableRows();
    this.pushTestableResponderCount = pushTestableRows.length;
    this.monitoredResponderCount = pushTestableRows.filter(el => el.monitored).length;
    this.allMonitored = this.pushTestableResponderCount > 0 && this.monitoredResponderCount === this.pushTestableResponderCount;
  }

  private refreshAllAlertable() {
    const pushTestableRows = this.getPushTestableRows();
    this.alertableResponderCount = pushTestableRows.filter(el => el.alertable).length;
    this.allAllertable = pushTestableRows.length > 0 && this.alertableResponderCount === pushTestableRows.length;
  }

  private refreshAllDeleteOld() {
    const pushTestableRows = this.getPushTestableRows();
    this.deleteHistoryResponderCount = pushTestableRows.filter(el => el.deleteHistory).length;
    this.allDeleteHistory = pushTestableRows.length > 0 && this.deleteHistoryResponderCount === pushTestableRows.length;
  }

  private getPushTestableRows(): ConnectionMonitorEntry[] {
    return this.allRows.filter(row => row.testableWithPUSH);
  }

  private initColumns() {
    this.columnPicker.allColumns = [
      {
        name: 'Sender Party',
        prop: 'senderPartyName',
        secondProp: 'senderPartyId',
        width: 10,
        cellTemplate: this.partyCellTemplate,
        sortable: true
      },
      {
        name: 'Responder Party',
        prop: 'partyName',
        secondProp: 'partyId',
        width: 10,
        cellTemplate: this.partyCellTemplate,
        sortable: true
      },
      {
        cellTemplate: this.operationalSettingsTemplate,
        name: 'Monitoring Settings',
        prop: 'operationalSettings',
        width: 45,
        canAutoResize: true,
        sortable: false
      },
      {
        cellTemplate: this.connectionStatusTemplate,
        name: 'Connection Status',
        prop: 'connectionStatus',
        width: 170,
        canAutoResize: true,
        sortable: false
      },
      {
        cellTemplate: this.rowActions,
        name: 'Actions',
        prop: 'actions',
        width: 30,
        canAutoResize: true,
        sortable: false
      }
    ];
    this.columnPicker.selectedColumns = this.columnPicker.allColumns;
  }

  formatDate(dt) {
    return dt ? moment(dt).fromNow() : '';
  }

  async toggleConnectionMonitor(row: ConnectionMonitorEntry) {
    let newValue = row.monitored;
    let newValueText = `${(newValue ? 'enabled' : 'disabled')}`;

    try {
      await this.connectionsMonitorService.setMonitorState(row.senderPartyId, row.partyId, newValue);
      row.monitored = newValue;
      this.refreshAllMonitored();
      this.alertService.success(`Monitoring ${newValueText} for <b>${row.partyId}</b>`);
    } catch (err) {
      row.monitored = !newValue;
      this.refreshAllMonitored();
      this.alertService.exception(`Monitoring could not be ${newValueText} for <b>${row.partyId}</b>:<br>`, err);
    }
  }

  async toggleAlertable(row: ConnectionMonitorEntry) {
    let newValue = row.alertable;
    let newValueText = `${(newValue ? 'enabled' : 'disabled')}`;

    try {
      await this.connectionsMonitorService.setAlertableState(row.senderPartyId, row.partyId, newValue);
      row.alertable = newValue;
      this.refreshAllAlertable();
      this.alertService.success(`Alert generation ${newValueText} for <b>${row.partyId}</b>`);
    } catch (err) {
      row.alertable = !newValue;
      this.refreshAllAlertable();
      this.alertService.exception(`Alert generation could not be ${newValueText} for <b>${row.partyId}</b>:<br>`, err);
    }
  }

  async toggleDeleteHistory(row: ConnectionMonitorEntry) {
    let newValue = row.deleteHistory;
    let newValueText = `${(newValue ? 'enabled' : 'disabled')}`;

    try {
      await this.connectionsMonitorService.setDeleteHistoryState(row.senderPartyId, row.partyId, newValue);
      row.deleteHistory = newValue;
      this.refreshAllDeleteOld();
      this.alertService.success(`Delete history ${newValueText} for <b>${row.partyId}</b>`);
    } catch (err) {
      row.deleteHistory = !newValue;
      this.refreshAllDeleteOld();
      this.alertService.exception(`Delete history could not be ${newValueText} for <b>${row.partyId}</b>:<br>`, err);
    }
  }

  async sendTestMessage(row: ConnectionMonitorEntry, processingType: string) {
    row.status = 'PENDING';
    try {
      await this.connectionsMonitorService.sendTestMessage(row.partyId, row.senderPartyId, processingType);
    } catch (ex) {
      row.status = 'BROKEN';
      row.error = ex.error;
      this.alertService.exception('Problems while submitting test', ex);
    } finally {
      await this.refreshMonitor(row);
    }
  }

  async refreshMonitor(row: ConnectionMonitorEntry) {
    let refreshedRow = await this.connectionsMonitorService.getMonitor(row.senderPartyId, row.partyId);
    Object.assign(row, refreshedRow);

    if (row.status == 'PENDING') {
      window.setTimeout(() => this.refreshMonitor(row), 1500);
    }
  }

  openDetails(row: ConnectionMonitorEntry) {
    this.dialogsService.open(ConnectionDetailsComponent, {
      data: {
        senderPartyId: row.senderPartyId,
        partyId: row.partyId,
        testableWithPUSH: row.testableWithPUSH,
        testableWithPULL: row.testableWithPULL
      }
    }).afterClosed().subscribe(result => {
      this.refreshMonitor(row);
    });
  }

  openOperationalSettings(row: ConnectionMonitorEntry) {
    this.selectedOperationalSettingsRow = row;
    this.dialogsService.open(this.operationalSettingsDialogTemplate, {
      autoFocus: false,
      width: '420px'
    });
  }

  openGlobalMonitoringSettings() {
    this.refreshAllMonitored();
    this.refreshAllAlertable();
    this.refreshAllDeleteOld();
    this.dialogsService.open(this.globalMonitoringSettingsDialogTemplate, {
      autoFocus: false,
      width: '420px'
    });
  }


  onCurrentSenderPartyId($event: MatSelectChange) {
    console.log($event)
    this.setCurrentSenderPartyId($event.value);
  }

  private async setCurrentSenderPartyId(value: any) {
    this.currentSenderPartyId = value;
    await this.getDataAndSetResults();
  }

  async toggleMonitorAll() {
    let newState = this.allMonitored;
    let newStateText = `${(newState ? 'enabled' : 'disabled')}`;

    let active: ConnectionMonitorEntry[] = this.getPushTestableRows();
    active.forEach(row => {
      row['originalMonitored'] = row.monitored;
      row.monitored = newState;
    });
    this.refreshAllMonitored();
    try {
      await this.connectionsMonitorService.setMonitorStateForAll(this.currentSenderPartyId, active, newState);
      this.alertService.success(`Monitoring ${newStateText} for all parties`);
    } catch (err) {
      active.forEach(row => row.monitored = row['originalMonitored']);
      this.alertService.exception(`Monitoring could not be ${newStateText} for all parties`, err);
    } finally {
      this.refreshAllMonitored();
    }
  }

  async toggleAlertableAll() {
    let newState = this.allAllertable;
    let newStateText = `${(newState ? 'enabled' : 'disabled')}`;

    let active: ConnectionMonitorEntry[] = this.getPushTestableRows();
    active.forEach(row => {
      row['originalAlertable'] = row.alertable;
      row.alertable = newState;
    });
    this.refreshAllAlertable();
    try {
      await this.connectionsMonitorService.setAlertableStateForAll(this.currentSenderPartyId, active, newState);
      this.alertService.success(`Alert generation ${newStateText} for all parties`);
    } catch (err) {
      active.forEach(row => row.alertable = row['originalAlertable']);
      this.alertService.exception(`Alert generation could not be ${newStateText} for all parties`, err);
    } finally {
      this.refreshAllAlertable();
    }
  }

  async toggleDeleteAllHistory() {
    let newState = this.allDeleteHistory;
    let newStateText = `${(newState ? 'enabled' : 'disabled')}`;

    let active: ConnectionMonitorEntry[] = this.getPushTestableRows();
    active.forEach(row => {
      row['originalDeleteOld'] = row.deleteHistory;
      row.deleteHistory = newState;
    });
    this.refreshAllDeleteOld();
    try {
      await this.connectionsMonitorService.setDeleteHistoryStateForAll(this.currentSenderPartyId, active, newState);
      this.alertService.success(`Delete history ${newStateText} for all parties`);
    } catch (err) {
      active.forEach(row => row.deleteHistory = row['originalDeleteOld']);
      this.alertService.exception(`Delete history could not be ${newStateText} for all parties`, err);
    } finally {
      this.refreshAllDeleteOld();
    }
  }


  async showErrors(row) {
    try {
      let searchParams = new HttpParams();
      searchParams = searchParams.append('userMessageId', row.lastSent.messageId);
      let result = await this.http.get<any>(ConnectionsMonitorService.TESTING_ERRORS_URL, {params: searchParams}).toPromise();
      if (result) {
        let httpErrorResponse = new HttpErrorResponse({error: result});
        this.alertService.exception('', httpErrorResponse);
      }
    } catch (ex) {
      this.alertService.exception('', ex);
    }
  }

  anyPushTestable() {
    return this.allRows.some(el => el.testableWithPUSH);
  }

  canSendPullRequests() {
    return true; // TODO: check pmode to see if there are any pull requests to be sent - EDELIVERY-14841
  }

  async sendPullRequests() {
    let result = await this.http.post(ConnectionsMonitorService.PULL_REQUESTS_URL, null).toPromise();
    this.alertService.success('Pull requests sent: ' + result);
  }
}
