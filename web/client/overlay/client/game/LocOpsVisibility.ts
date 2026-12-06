/**
 * OSRS set_hide_loc_actions (hidelocops): one boolean for the whole client, like hidenpcops. While it is set a
 * loc offers Examine and none of its actions.
 */
export class LocOpsVisibility {
    hidden = false;

    set(hidden: boolean): void {
        this.hidden = hidden === true;
    }

    clear(): void {
        this.hidden = false;
    }
}

export const locOpsVisibility = new LocOpsVisibility();
