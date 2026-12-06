
/**
 * @export
 * @interface IaiagentFacade
 */
export interface IaiagentFacade {

    /**
     * @returns {Promise<any[]>}
     * @memberof IaiagentFacade
     */
    findAll(): Promise<any[]>;
}