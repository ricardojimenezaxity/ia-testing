import { aiagentService } from "../../services";
import { IaiagentFacade } from "./interface";


/**
 * @export
 * @implements {IaiagentModelService}
 */
const aiagentFacade: IaiagentFacade = {
    /**
     * @returns {Promise < any[] >}
     * @memberof aiagentFacade
     */
    async findAll(): Promise<any[]> {

        let aiagent = await aiagentService.findAll();
        return aiagent;
    }
}

export default aiagentFacade;