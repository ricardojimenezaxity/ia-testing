process.env.NODE_ENV = 'test'

import { expect } from "chai";
import { aiagentService } from "../../src/services";
import { db } from '../../src/config/connection/database';
import aiagent from "../../src/models/aiagent.model";


describe('aiagentService Test', () => {

  before('Init', async() => {
    await db.sync({ force: true});
    await aiagent.create({
      id: 1,
      name: 'test',
      createdAt: '2020-01-01',
      updatedAt: '2020-01-01'
    });
    await aiagent.create({
      id: 2,
      name: 'test2',
      createdAt: '2020-01-01',
      updatedAt: '2020-01-01'
    });

    //Para lanzar pruebas con kafka
    // let topics = [
    //   'pruebas',
    //   'test'
    // ];
    // try{
    //     await Kafka.init(topics);
    //     console.log('Connected to Kafka');

    // }catch(err){
    //     console.log('Error', err);
    // }
  });

  describe('FindAll', () => {
    it('should return two users', async () => {
      const aiagent: any[] = await aiagentService.findAll();
      expect(2).equal(aiagent.length);
    });
  });

});