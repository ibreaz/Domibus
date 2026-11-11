import {Component, Input, OnInit, ChangeDetectionStrategy} from '@angular/core';
import {IPageableList} from '../mixins/ipageable-list';
import BaseListComponent from '../mixins/base-list.component';

@Component({
  selector: 'grid-header',
  templateUrl: './grid-header.component.html',
  styleUrls: ['./grid-header.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class GridHeaderComponent implements OnInit {

  constructor() {
  }

  @Input()
  parent: BaseListComponent<any> & IPageableList;

  @Input()
  gridId: string;

  ngOnInit() {
  }

  onSelectedColumnsChanged($event: Array<any>) {
    this.parent.columnPicker.changeSelectedColumns($event);
  }

  onResetColumns() {
    if (this.parent && this.parent.columnPicker) {
      this.parent.columnPicker.resetColumns();
    }
  }

}
