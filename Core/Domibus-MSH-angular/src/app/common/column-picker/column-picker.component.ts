import {Component, EventEmitter, Input, OnChanges, Output, SimpleChanges, ChangeDetectionStrategy} from '@angular/core';
import {AlertService} from '../alert/alert.service';

@Component({
  selector: 'app-column-picker',
  templateUrl: './column-picker.component.html',
  styleUrls: ['./column-picker.component.css'],
  changeDetection: ChangeDetectionStrategy.Eager,
  standalone: false
})
export class ColumnPickerComponent implements OnChanges {

  columnSelection: boolean;

  @Input()
  gridId: string;

  @Input()
  allColumns = [];

  @Input()
  selectedColumns = [];

  @Output()
  onSelectedColumnsChanged = new EventEmitter<Array<any>>();

  @Output()
  onResetColumns = new EventEmitter<void>();

  constructor(private alertService: AlertService) {
  }

  ngOnChanges(changes: SimpleChanges) {
    this.allColumns.forEach(col => col.isSelected = this.isChecked(col));
  }

  toggleColumnSelection() {
    this.columnSelection = !this.columnSelection;
    this.alertService.clearAlert();
  }

  /*
  * Note: if an 'Actions' column exists, it will be the last one of the array
  * */
  toggle(column) {
    window.setTimeout(() => {
      this.selectedColumns = this.allColumns.filter(col => col.isSelected);
      this.onSelectedColumnsChanged.emit(this.selectedColumns);
    });
    this.alertService.clearAlert();
  }

  selectAllColumns() {
    this.selectedColumns = [...this.allColumns];
    this.allColumns.forEach(col => col.isSelected = true);
    this.onSelectedColumnsChanged.emit(this.selectedColumns);
    this.alertService.clearAlert();
  }

  selectNoColumns() {
    this.selectedColumns = [];
    this.allColumns.forEach(col => col.isSelected = false);
    this.onSelectedColumnsChanged.emit(this.selectedColumns);
    this.alertService.clearAlert();
  }

  saveColumns() {
    this.selectedColumns = this.allColumns.filter(col => col.isSelected);
    this.onSelectedColumnsChanged.emit(this.selectedColumns);
    if (this.gridId) {
      try {
        const colNames = this.selectedColumns.map(col => col.name);
        localStorage.setItem('grid_columns_' + this.gridId, JSON.stringify(colNames));
      } catch (e) {
        console.error('Error saving column configuration to localStorage', e);
      }
    }
    this.alertService.clearAlert();
  }

  resetColumns() {
    if (this.gridId) {
      try {
        localStorage.removeItem('grid_columns_' + this.gridId);
      } catch (e) {
        console.error('Error removing column configuration from localStorage', e);
      }
    }
    this.onResetColumns.emit();
    this.alertService.clearAlert();
  }

  isChecked(col) {
    const isChecked = this.selectedColumns.find(c => c.name === col.name) != null;
    return isChecked;
  }
}
