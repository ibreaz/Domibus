export class ColumnPickerBase {
  gridId: string;
  columnSelection: boolean;
  allColumns = [];
  selectedColumns = [];
  defaultSelected = [];

  changeSelectedColumns(newSelectedColumns: Array<any>, applyDefaultWidths = true) {
    newSelectedColumns.forEach(col => {
      if (applyDefaultWidths && !col.width) {
        col.width = 200;
      }
      if (applyDefaultWidths && !col.minWidth) {
        col.minWidth = 190;
      }
    });
    this.selectedColumns = newSelectedColumns;
    this.allColumns.forEach(col => col.isSelected = this.selectedColumns.some(c => c.name === col.name));
    if (!this.defaultSelected || !this.defaultSelected.length) {
      this.defaultSelected = [...newSelectedColumns];
    }
  }

  initColumns(allColumns: Array<any>, defaultSelected: Array<any>, gridId?: string) {
    this.allColumns = allColumns || [];
    this.defaultSelected = [...(defaultSelected || [])];
    if (gridId) {
      this.gridId = gridId;
    }
    if (!this.checkLocalStorage()) {
      this.changeSelectedColumns(this.defaultSelected, false);
    }
  }

  checkLocalStorage(gridId?: string): boolean {
    if (gridId) {
      this.gridId = gridId;
    }
    const saved = this.getSavedColumns();
    if (saved && Array.isArray(saved) && saved.length) {
      this.changeSelectedColumns(this.allColumns.filter(col => saved.includes(col.name)), false);
      return true;
    }
    return false;
  }

  getSavedColumns(): string[] | null {
    if (!this.gridId) {
      return null;
    }
    try {
      const stored = localStorage.getItem('grid_columns_' + this.gridId);
      if (stored) {
        return JSON.parse(stored);
      }
    } catch (e) {
      console.error('Error reading column configuration from localStorage', e);
    }
    return null;
  }

  saveColumns(): void {
    if (!this.gridId) {
      return;
    }
    try {
      const colNames = this.selectedColumns.map(col => col.name);
      localStorage.setItem('grid_columns_' + this.gridId, JSON.stringify(colNames));
    } catch (e) {
      console.error('Error saving column configuration to localStorage', e);
    }
  }

  resetColumns(): void {
    if (this.gridId) {
      try {
        localStorage.removeItem('grid_columns_' + this.gridId);
      } catch (e) {
        console.error('Error removing column configuration from localStorage', e);
      }
    }
    if (this.defaultSelected && this.defaultSelected.length) {
      this.changeSelectedColumns([...this.defaultSelected], false);
    }
  }

}

