import {Component, OnInit, ChangeDetectionStrategy} from '@angular/core';
import {DomibusInfoService} from '../../common/appinfo/domibusinfo.service';

@Component({
  templateUrl: 'not-authorized.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})

/**
 * @author Catalin Enache
 * @since 4.1
 */
export class NotAuthorizedComponent implements OnInit {
  supportTeamInfoName: string;
  supportTeamInfoEmail: string;

  constructor(private domibusInfoService: DomibusInfoService) {
  }

  async ngOnInit() {
    const supportTeamInfo = await this.domibusInfoService.getSupportTeamInfo();
    this.supportTeamInfoName = supportTeamInfo.name;
    this.supportTeamInfoEmail = supportTeamInfo.email;
  }

}
