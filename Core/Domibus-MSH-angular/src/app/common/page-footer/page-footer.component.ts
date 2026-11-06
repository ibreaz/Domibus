import {Component, Input, OnInit, ChangeDetectionStrategy} from '@angular/core';
import BaseListComponent from '../mixins/base-list.component';
import {IModifiableList} from '../mixins/imodifiable-list';

@Component({
  templateUrl: 'page-footer.component.html',
  selector: 'page-footer',
  styleUrls: ['./page-footer.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})

export class PageFooterComponent implements OnInit {

  constructor() {
  }

  @Input()
  parent: BaseListComponent<any> & IModifiableList;

  @Input()
  isAddVisible: boolean = true;

  @Input()
  isEditVisible: boolean = true;

  @Input()
  editText = 'Edit'

  async ngOnInit() {
  }

}
