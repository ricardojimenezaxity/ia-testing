import { IaiagentService } from "./interface";
import aiagent from "../../models/aiagent.model";


/**
 * @export
 * @implements {IaiagentModelService}
 */
const aiagentService: IaiagentService = {
    /**
     * @returns {Promise < any[] >}
     * @memberof aiagentFacade
     */
    async findAll(): Promise<any[]> {
        // Para enviar un mensaje a kafka
        // await Kafka.send("test", 'Hello');
        return aiagent.findAll();
    }
}

export default aiagentService;