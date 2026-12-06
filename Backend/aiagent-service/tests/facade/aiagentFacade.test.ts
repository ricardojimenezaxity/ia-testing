process.env.NODE_ENV = 'test'

import { expect } from "chai";
import aiagentFacade from '../../src/facade/aiagent/facade';
import { db } from '../../src/config/connection/database';
import aiagent from "../../src/models/aiagent.model";


describe('aiagentFacade Test', () => {

    before('Init', async() => {
        await db.sync({ force: true});
        await aiagent.create({
        id: 1,
        name: 'test',
        createdAt: '2020-01-01',
        updatedAt: '2020-01-01'
        });

        //Para lanzar pruebas con kafka
        // let topics = [
        //     'pruebas',
        //     'test'
        // ];
        // try{
        //     await Kafka.init(topics);
        //     console.log('Connected to Kafka');

        // }catch(err){
        //     console.log('Error', err);
        // }
    });
  
    describe('FindAll', () => {
        it('should return one user', async () => {
            const aiagent: any[] = await aiagentFacade.findAll();
            expect(1).equal(aiagent.length);
        });
    });
});